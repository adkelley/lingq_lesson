(ns lingq-lesson.lingq
  (:require
   [cheshire.core :as json]
   [clojure.string :as str]
   [hato.client :as hc])
  (:import java.nio.charset.StandardCharsets))

;; LingQ tokenizes imported lessons asynchronously.  Fifteen seconds was too
;; short for larger lessons (and left an otherwise successfully-created lesson
;; stranded without its audio).  Keep polling for a bounded amount of time so
;; a genuinely stuck lesson still fails instead of hanging forever.
(def ^:private tokenization-poll-interval-seconds 5)
(def ^:private tokenization-max-wait-seconds 180)
(def ^:private max-retries 3)
(def ^:private timestamp-poll-interval-seconds 5)
(def ^:private timestamp-max-wait-seconds 120)
(def ^:private default-retry-after-seconds 30)
(def ^:private lingq-api-key (System/getenv "LINGQ_API_KEY"))

(defn parse-json-body [body]
  (when (seq body)
    (json/decode body keyword)))

(defn encode [value]
  (json/encode value))

(defn redact-headers [headers]
  (cond-> headers
    (and (map? headers) (contains? headers "authorization"))
    (assoc "authorization" "[REDACTED]")))

(defn status-message [status]
  (case status
    429 "LingQ returned status 429 (rate limited). Slow down requests or retry after the Retry-After interval."
    401 "LingQ returned status 401. Check that LINGQ_API_KEY is set and valid."
    403 "LingQ returned status 403. Your API key does not have access to this resource."
    (str "LingQ returned status " status ".")))

(defn- response-error-message
  [status parsed-body body]
  (str (status-message status)
       (when (seq (str parsed-body))
         (str " " parsed-body))
       (when (and (nil? parsed-body) (seq body))
         (str " " body))))

(defn throw-response-error [response request-headers]
  (let [{:keys [status body headers]} response
        parsed-body (parse-json-body body)]

    (throw
     (ex-info (response-error-message status parsed-body body)
              {:status status
               :headers headers
               :body parsed-body
               :response {:status status
                          :headers headers
                          :body body
                          :opts {:headers (redact-headers request-headers)}}}))))

(defn- body->str [body]
  (cond
    (string? body) body
    (instance? (Class/forName "[B") body)
    (String. body StandardCharsets/UTF_8)
    :else
    (some-> body str)))

(defn- request-headers []
  (when (str/blank? lingq-api-key)
    (throw (ex-info "lingq-api-key is not set" {})))
  {"authorization" (format "Token %s" lingq-api-key)})

(defn- retry-after-seconds
  "Reads the Retry-After response header (seconds form), falling back to a
  default when it is absent or not an integer."
  [response]
  (or (some-> (get-in response [:headers "retry-after"]) str/trim parse-long)
      default-retry-after-seconds))

(defn- post-with-retry
  "POSTs to url, retrying on HTTP 429 up to max-retries, sleeping for the
  Retry-After interval between attempts. hato rebuilds the multipart body on
  each call, so the file/text parts are re-sent intact."
  [url opts]
  (loop [attempt 1]
    (let [response (try
                     (hc/post url opts)
                     (catch Exception e
                       (throw (ex-info "Failed to post import request" {:url url} e))))]
      (if (and (= 429 (:status response)) (< attempt max-retries))
        (let [secs (retry-after-seconds response)]
          (println (format "Rate limited (429); retrying in %ds (attempt %d/%d)"
                           secs attempt max-retries))
          (Thread/sleep (* secs 1000))
          (recur (inc attempt)))
        response))))

(defn- image-file [image]
  (when image
    (with-open [stream (java.io.ByteArrayInputStream. image)]
      (let [content-type (java.net.URLConnection/guessContentTypeFromStream stream)
            filename (case content-type
                       "image/jpeg" "cover.jpg"
                       "image/png"  "cover.png"
                       (throw (ex-info "Expected a JPEG or PNG cover image"
                                       {:content-type content-type})))]
        {:name "image"
         :content image
         :file-name filename
         :content-type content-type}))))

(defn- multipart-parts
  "Builds the import POST body. `tags` and `description` are sent here (verified
  to persist on import — re-GET to see them, the 201 echo omits tags), so the
  only field left for the follow-up PATCH is `audio`."
  [{:keys [title text status image level tags description original-url course-id]}]
  (cond-> [{:name "title" :content title}
           {:name "file"
            :content (.getBytes text StandardCharsets/UTF_8)
            :file-name "article.txt"
            :content-type "text/plain; charset=UTF-8"}
           {:name "filename" :content "article.txt"}
           {:name "status" :content status}
           {:name "level" :content (str level)}
           {:name "tags" :content (str/join "," tags)}
           {:name "save" :content "true"}]
    description
    (conj {:name "description" :content description})
    original-url
    (conj {:name "originalUrl" :content original-url})
    image
    (conj (image-file image))
    course-id
    (conj {:name "collection"
           :content (str course-id)})))

(defn- post-import-request [multipart]
  ;; v3 import endpoint (v2 /lessons/ is obsolete). We import the .srt as a FILE
  ;; (the web "Text Files & Ebooks" path / importEbook() builder), NOT as `text`:
  ;;   title, file, filename, status, save=true  (multipart/form-data)
  ;; Uploaded as a file, LingQ parses the SubRip timestamps for audio sync — which
  ;; sending the .srt as plain `text` does not do. save=true commits the lesson
  ;; (201); without it the endpoint only parses and returns 200. hato fills the
  ;; file part's filename from the File's name. Audio/tags/description are attached
  ;; afterward via PATCH (see -main) once tokenization unlocks the lesson.
  (let [url "https://www.lingq.com/api/v3/ja/lessons/import/"
        response (post-with-retry url {:headers (request-headers)
                                       :multipart multipart
                                       :throw-exceptions false})
        {:keys [body status]} response
        response-body (body->str body)
        parsed-body (parse-json-body response-body)]
    ;; (println "HTTP status:" status)
    ;; (println "Location:" (get-in response [:headers "location"]))
    ;; (println "lesson id:" (or (:id parsed-body) (:pk parsed-body) "<none in body>"))
    (when-not (<= 200 status 299)
      (throw-response-error (assoc response :body response-body) (request-headers)))
    (when-not parsed-body
      (throw (ex-info "No body in response" {:status status :body response-body})))
    parsed-body))

(defn- patch-lesson-audio
  "Attaches audio to an existing lesson, mirroring the web app's updateLesson():
  PATCH /lessons/{id}/ with an `audio` file part. Audio is transcoded async
  (watch audioPending). Audio still needs the post-lock timing (a PATCH during
  the tokenization lock returns 200 but drops the audio); tags/description are
  set at import time instead (see multipart-parts)."
  [lesson-id audio]
  (println "Uploading audio…")
  (let [url (format "https://www.lingq.com/api/v3/ja/lessons/%s/" lesson-id)
        multipart [{:name "audio"
                    :content audio
                    :file-name "article.mp3"
                    :content-type "audio/mpeg"}]
        response (hc/patch url {:headers (request-headers)
                                :multipart multipart
                                :throw-exceptions false})
        {:keys [body status]} response
        response-body (body->str body)
        parsed-body (parse-json-body response-body)]
    ;; (println "PATCH status:" status)
    (when-not (<= 200 status 299)
      (throw-response-error (assoc response :body response-body) (request-headers)))
    parsed-body))

(defn- get-lesson-response [lesson-id]
  (let [url (format "https://www.lingq.com/api/v3/ja/lessons/%s/"
                    lesson-id)]
    (hc/get url {:headers (request-headers)
                 :throw-exceptions false})))

(defn- get-lesson [lesson-id]
  (let [response (get-lesson-response lesson-id)
        {:keys [body status]} response
        response-body (body->str body)]
    (when-not (<= 200 status 299)
      (throw-response-error
       (assoc response :body response-body)
       (request-headers)))
    (parse-json-body response-body)))

(defn- wait-for-tokenization
  "Fetches a lesson by id so we can verify what actually stuck server-side.
  Right after import LingQ locks the lesson while it tokenizes the text
  (400 {:errorType \"locked\" :isLocked \"TOKENIZE_TEXT\"}); we poll past that."
  [lesson-id]
  (println "Waiting for tokenization to finish…")
  (loop [elapsed 0]
    (let [response (get-lesson-response lesson-id)
          {:keys [body status]} response
          response-body (body->str body)
          parsed-body (parse-json-body response-body)]
      (cond
        (<= 200 status 299)
        parsed-body

        (and (= 400 status) (= "locked" (:errorType parsed-body))
             (< elapsed tokenization-max-wait-seconds))
        (let [wait-seconds (min tokenization-poll-interval-seconds
                                (- tokenization-max-wait-seconds elapsed))]
          (println (format "  lesson locked (%s); retrying in %ds (%ds/%ds elapsed)"
                           (:isLocked parsed-body) wait-seconds elapsed
                           tokenization-max-wait-seconds))
          (Thread/sleep (* wait-seconds 1000))
          (recur (+ elapsed wait-seconds)))

        :else
        (throw-response-error (assoc response :body response-body) (request-headers))))))

(defn- wait-for-audio [lesson-id]
  (loop [elapsed 0]
    (let [lesson (get-lesson lesson-id)]
      (cond
        (and (seq (:audioUrl lesson))
             (false? (:audioPending lesson)))
        lesson

        (>= elapsed tokenization-max-wait-seconds)
        (throw (ex-info "Timed out waiting for audio to be processed"
                        {:lesson-id lesson-id
                         :audioPending (:audioPending lesson)}))

        :else
        (let [wait-seconds (min tokenization-poll-interval-seconds
                                (- tokenization-max-wait-seconds elapsed))]
          (println "Waiting for audio processing…")
          (Thread/sleep (* wait-seconds 1000))
          (recur (+ elapsed wait-seconds)))))))

(defn- generate-timestamps [lesson-id]
  (println "Generating timestamps…")
  (let [url (format "https://www.lingq.com/api/v3/ja/lessons/%s/genaudio/"
                    lesson-id)]
    (hc/post url {:headers (request-headers)
                  :throw-exceptions false})))

(defn- wait-for-timestamps [lesson-id]
  (loop [elapsed 0]
    (let [lesson (get-lesson lesson-id)]
      (cond
        (nil? (:isLocked lesson))
        lesson

        (>= elapsed timestamp-max-wait-seconds)
        (throw (ex-info "Timed out waiting for timestamps"
                        {:lesson-id lesson-id}
                        {:isLocked (:isLocked lesson)}))
        :else
        (let [wait-seconds (min timestamp-poll-interval-seconds (- timestamp-max-wait-seconds elapsed))]
          (println (format "  lesson locked (%s); retrying in %ds (%ds/%ds elapsed)"
                           (:isLocked lesson) wait-seconds elapsed
                           timestamp-max-wait-seconds))
          (Thread/sleep (* wait-seconds 1000))
          (recur (+ elapsed wait-seconds)))))))

(defn create-lesson
  [lesson]
  (let [{:keys [audio title text status level image tags description original-url course-id]} lesson
        _ (when (and (= "shared" status) (not image))
            (println "A cover image is required to share a lesson")
            (System/exit 1))
        multipart (multipart-parts {:title title
                                    :text text
                                    :status status
                                    :image image
                                    :level level
                                    :tags tags
                                    :original-url original-url
                                    :description description
                                    :course-id course-id})
        lesson (post-import-request multipart)
        id (:id lesson)]
    (if id
      (do
        ;; Tags/description were set at import. Only audio remains, and a PATCH on a
        ;; locked (tokenizing) lesson returns 200 but drops the audio, so wait for
        ;; the lock to clear first; get-lesson polls past it.
        (wait-for-tokenization id) ; text processing finished
        (patch-lesson-audio id audio)
        (wait-for-audio id)         ; audioUrl present, audioPending false
        (generate-timestamps id)
        (wait-for-timestamps id)
        ;; Re-fetch to confirm what stuck. Best-effort: a verify hiccup must not
        ;; fail the run. Audio transcodes async, so audioPending may be true right
        ;; after; duration matching the mp3 length means the file was accepted.
        (try
          (let [saved (get-lesson id)]
            (println "Lesson uploaded successfully!")
            (println "  title:        " (:title saved))
            (println "  description:  " (:description saved))
            (println "  lesson id:    " id)
            (println "  course id:    " (:collectionId saved))
            (println "  course title: " (:collectionTitle saved))
            (println "  audioUrl:     " (:audioUrl saved))
            (println (format "  duration:      %d seconds" (:duration saved)))
            (println "  wordCount:    " (:wordCount saved))
            (println "  tags:         " (:tags saved))
            (println "  level:        " (:level saved)))
          (catch Exception e
            (println "  (verify skipped:" (ex-message e) "— open the URL above)"))))
      (println "No lesson id in import response; skipping audio/tags attach.")))
  (System/exit 0))

(defn patch-lesson
  [lesson-id fields]
  (let [url (format "https://www.lingq.com/api/v3/ja/lessons/%s/" lesson-id)
        response (hc/patch url
                           {:headers (request-headers)
                            :form-params fields
                            :throw-exceptions false})
        {:keys [body status]} response
        response-body (body->str body)
        parsed-body (parse-json-body response-body)]
    (when-not (<= 200 status 299)
      (throw-response-error
       (assoc response :body response-body)
       (request-headers)))
    parsed-body))

(defn patch-course
  [course-id fields]
  (let [url (format "https://www.lingq.com/api/v3/ja/collections/%s/" course-id)
        response (hc/patch url
                           {:headers (request-headers)
                            :form-params fields
                            :throw-exceptions false})
        {:keys [body status]} response
        response-body (body->str body)
        parsed-body (parse-json-body response-body)]
    (when-not (<= 200 status 299)
      (throw-response-error
       (assoc response :body response-body)
       (request-headers)))
    parsed-body))

(defn- fetch-page
  [url]
  (let [response (hc/get url
                         {:headers (request-headers)
                          :throw-exceptions false})
        {:keys [body status]} response
        response-body (body->str body)
        parsed-body (parse-json-body response-body)]
    (when-not (<= 200 status 299)
      (throw-response-error
       (assoc response :body response-body)
       (request-headers)))
    parsed-body))

(defn get-my-lessons
  [course-id]
  (let [initial-url (format "https://www.lingq.com/api/v3/ja/collections/%s/lessons/" course-id)]
    (loop [url initial-url
           lessons []]
      (let [{:keys [results next]} (fetch-page url)
            lessons (into lessons results)]
        (if next
          (recur next lessons)
          lessons)))))

(defn get-my-collections
  [language]
  (let [url (format "https://www.lingq.com/api/v3/%s/collections/my/" language)
        response (hc/get url
                         {:headers (request-headers)
                          :throw-exceptions false})
        {:keys [body status]} response
        response-body (body->str body)
        parsed-body (parse-json-body response-body)]
    (when-not (<= 200 status 299)
      (throw-response-error
       (assoc response :body response-body)
       (request-headers)))
    parsed-body))

(defn merge-collections
  [from-course-id to-course-id]
  (let [from-lessons (get-my-lessons from-course-id)]
    (if (seq from-lessons)
      (doseq [lesson from-lessons]
        (patch-lesson (:id lesson) {:collection to-course-id}))
      (println "No lessons to merge."))))

(defn delete-collection
  [course-id]
  (let [url (format "https://www.lingq.com/api/v3/ja/collections/%s/" course-id)
        response (hc/delete url
                            {:headers (request-headers)
                             :throw-exceptions false})
        {:keys [body status]} response
        response-body (body->str body)
        parsed-body (parse-json-body response-body)]
    (when-not (<= 200 status 299)
      (throw-response-error
       (assoc response :body response-body)
       (request-headers)))
    parsed-body))

(defn delete-lesson
  [lesson-id]
  (let [url (format "https://www.lingq.com/api/v3/ja/lessons/%s/" lesson-id)
        response (hc/delete url
                            {:headers (request-headers)
                             :throw-exceptions false})
        {:keys [body status]} response
        response-body (body->str body)
        parsed-body (parse-json-body response-body)]
    (when-not (<= 200 status 299)
      (throw-response-error
       (assoc response :body response-body)
       (request-headers)))
    parsed-body))
