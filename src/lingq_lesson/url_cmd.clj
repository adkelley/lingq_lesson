(ns lingq-lesson.url-cmd
  (:require
   [clojure.string :as str]
   [lingq-lesson.audio-instructions :as audio-instructions]
   [lingq-lesson.lesson :as lesson]
   [lingq-lesson.lesson-options :as lesson-options]
   [lingq-lesson.lingq :as lingq]
   [lingq-lesson.openai.article-classifier :as openai-article-classifier]
   [lingq-lesson.openai.description :as desc]
   [lingq-lesson.openai.text-to-speech :as tts]
   [lingq-lesson.parser :as parser]
   [lingq-lesson.typesafe.article-classifier :as typesafe-article-classifier]))

(defn- validate-url!
  [url]
  (try
    (let [uri (java.net.URI. url)]
      (when-not (and (#{"http" "https"} (.getScheme uri))
                     (some? (.getHost uri)))
        (throw (ex-info "Invalid URL" {:url url})))
      url)
    (catch IllegalArgumentException cause
      (throw (ex-info "Invalid URL" {:url url} cause)))))

(defn- valid-url?
  [value]
  (try
    (validate-url! value)
    true
    (catch clojure.lang.ExceptionInfo _
      false)))

(def url-spec
  ;; TODO: Add a public/private option
  {:url          {:desc "URL of the article to use"
                  :require true
                  :no-doc true
                  :validate valid-url?}
   :voice        {:desc (str "Voice to use " (lesson-options/supported-values-desc tts/voices))
                  :require false
                  :validate tts/supported-voice?}
   :category        {:desc (str "Article subject category " (lesson-options/supported-values-desc audio-instructions/supported-categories))
                     :require false
                     :validate audio-instructions/supported-category?}
   :image        {:desc "Cover image to use"
                  :require false
                  :validate valid-url?
                  :default nil}
   :course-id    {:desc "LingQ course ID to assign the lesson to"
                  :require false
                  :default nil
                  :validate lesson-options/positive-course-id?}
   :jlpt-level  {:desc "JLPT level (N5-N1, above N1)"
                 :require false
                 :default nil
                 :coerce str/upper-case
                 :validate #(contains? lesson-options/choice->difficulty %)}
   :dry-run      {:desc "Assess article category and difficulty without creating a lesson"
                  :require false
                  :default false
                  :validate boolean?}
   :classifier  {:desc "Article classifier to use (typesafe, openai)"
                 :require false
                 :default "openai"
                 :validate #(contains? lesson-options/supported-classifiers %)}})

(def url-doc
  "Create a private Japanese LingQ lesson from an article URL. Other languages are not supported. Category determines narration instructions and the default voice.

  <url> is required and must be a valid URL.")

(defn- fail!
  [msg]
  (binding [*out* *err*]
    (println (str "Error: " msg)))
  (System/exit 1))

(defn- build-lesson
  [article source-url audio-result difficulty course-id]
  (merge article
         {:status "private"
          :level (:lingq-level difficulty)
          :audio audio-result
          :original-url (or (:original-url article) source-url)
          :course-id course-id}))

(defn- create-lesson!
  [opts]
  (let [source-url (:url opts)
        image-url (:image opts)
        article (parser/parse-article source-url image-url
                                      {:download-image? (not (:dry-run opts))})
        text (:text article)
        title (:title article)
        classification (when-not (and (:category opts) (:jlpt-level opts))
                         (case (:classifier opts)
                           "typesafe" (typesafe-article-classifier/article-text->classification! text)
                           "openai" (openai-article-classifier/article-text->classification! text)))
        difficulty (or (lesson-options/choice->difficulty (:jlpt-level opts)) (lesson-options/choice->difficulty (:jlpt-level classification)))
        category (or (:category opts) (:category classification))
        description (desc/resolve-description! (:description article) text (:dry-run opts))]
    (lesson-options/print-assessment! title description category difficulty)
    (when-not (:dry-run opts)
      (let [course-id (or (:course-id opts)
                          (lesson-options/resolve-course-id
                           category
                           (:results (lingq/get-my-collections "ja"))))
            audio (lesson/create-audio! (str title "\n\n" text)
                                        {:title title :category category :voice (:voice opts)})
            lesson (build-lesson (assoc article :description description)
                                 source-url
                                 audio
                                 difficulty
                                 course-id)]
        (lingq/create-lesson lesson)))))

(defn url
  [{:keys [opts]}]
  (try
    (create-lesson! opts)
    (catch clojure.lang.ExceptionInfo e
      (fail! (str (ex-message e) " " (pr-str (ex-data e)))))))
