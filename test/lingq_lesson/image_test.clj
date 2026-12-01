(ns lingq-lesson.image-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing use-fixtures]]
   [hato.client :as http]
   [lingq-lesson.api :as api]
   [lingq-lesson.openai :as openai]
   [lingq-lesson.openai.image :as image]))

(use-fixtures :each
  (fn [run-test]
    (with-redefs [openai/api-key (constantly "secret")]
      (run-test))))

(defn- encode-base64 [^String text]
  (.encodeToString (java.util.Base64/getEncoder) (.getBytes text "UTF-8")))

(defn- image-response [content]
  {:status 200
   :body (api/encode {:data [{:b64_json (encode-base64 content)}]})})

(defn- sent-request
  "Returns the URL and options that generate! posts for the text."
  [text]
  (let [request (atom nil)]
    (with-redefs [http/post (fn [url opts]
                              (reset! request {:url url :opts opts})
                              (image-response "image"))]
      (image/generate! text))
    @request))

(defn- generate-error
  "Returns the exception generate! throws for the response, or nil."
  [response]
  (with-redefs [http/post (constantly response)]
    (try
      (image/generate! "朝の湖です。")
      nil
      (catch clojure.lang.ExceptionInfo e e))))

(deftest generate-returns-the-decoded-image-bytes
  (with-redefs [http/post (constantly (image-response "png-bytes"))]
    (let [result (image/generate! "朝の湖です。")]
      (is (bytes? result))
      (is (= "png-bytes" (String. ^bytes result "UTF-8"))))))

(deftest generate-posts-an-authorized-json-request
  (let [{:keys [url opts]} (sent-request "朝の湖です。")
        body (api/decode (:body opts))]
    (is (= openai/images-url url))
    (is (= "Bearer secret" (get-in opts [:headers "authorization"])))
    (is (= "application/json" (get-in opts [:headers "content-type"])))
    (is (false? (:throw-exceptions opts)))
    (is (= {:model "gpt-image-2.6-flare"
            :size "1024x1024"
            :quality "medium"
            :output_format "png"}
           (dissoc body :prompt)))
    (is (str/includes? (:prompt body) "朝の湖です。"))))

(deftest generate-limits-the-transcript-in-the-prompt
  (let [text (str (str/join (repeat 4000 "湖")) "終")
        prompt (-> (sent-request text) :opts :body api/decode :prompt)]
    (is (str/ends-with? prompt (subs text 0 4000)))
    (is (not (str/includes? prompt "終")))))

(deftest generate-reports-an-error-status-and-redacts-the-key
  (let [error (generate-error
               {:status 401
                :headers {}
                :body (api/encode {:error {:message "Bad key"}})})]
    (is (some? error))
    (is (str/includes? (str (ex-message error)) "Bad key"))
    (is (= 401 (:status (ex-data error))))
    (is (= "[REDACTED]"
           (get-in (ex-data error) [:response :opts :headers "authorization"])))))

(deftest generate-rejects-a-response-without-image-data
  (doseq [body [{} {:data []} {:data [{}]}]]
    (testing (pr-str body)
      (let [error (generate-error {:status 200 :body (api/encode body)})]
        (is (= "OpenAI returned no image data." (some-> error ex-message)))))))

(deftest generate-requires-an-api-key-before-posting
  (let [posts (atom 0)]
    (with-redefs [openai/api-key (constantly nil)
                  http/post (fn [_ _] (swap! posts inc))]
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"OPENAI_API_KEY"
                            (image/generate! "朝の湖です。")))
      (is (zero? @posts)))))
