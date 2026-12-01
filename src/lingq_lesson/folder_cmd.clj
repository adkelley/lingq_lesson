(ns lingq-lesson.folder-cmd
  (:require
   [babashka.fs :as fs]
   [clojure.string :as str]
   [lingq-lesson.audio-instructions :as audio-instructions]
   [lingq-lesson.lesson :as lesson]
   [lingq-lesson.lesson-options :as lesson-options]
   [lingq-lesson.lingq :as lingq]
   [lingq-lesson.openai.article-classifier :as openai-article-classifier]
   [lingq-lesson.openai.description :as desc]
   [lingq-lesson.openai.image :as image]
   [lingq-lesson.openai.text-to-speech :as tts]
   [lingq-lesson.typesafe.article-classifier :as typesafe-article-classifier]))

(defn find-cover-image!
  "Returns the path of the cover image in the folder."
  [folder-path]
  (let [files (fs/list-dir folder-path)
        images (filter #(and (contains? #{"jpg" "jpeg" "png"} (some-> (fs/extension %) str/lower-case))
                             (fs/regular-file? %))
                       files)]
    (when (> (count images) 1)
      (throw (ex-info "Expected at most one .jpg, .jpeg, or .png file"
                      {:folder (str folder-path)
                       :found (mapv str images)})))

    (some-> (first images) str)))

(defn- article-file?
  [path]
  (and (fs/regular-file? path)
       (contains? #{"md" "txt"} (some-> (fs/extension path) str/lower-case))))

(defn read-article!
  "Returns the title and text content of the article file in the folder.
  Throws if the folder doesn't contain exactly one .md or .txt file, or if
  the article is blank."
  [folder-path]
  (let [articles (filterv article-file? (fs/list-dir folder-path))]
    (when-not (= 1 (count articles))
      (throw (ex-info "Expected exactly one .md or .txt file in the folder"
                      {:folder (str folder-path)
                       :found (mapv str articles)})))
    (let [article (first articles)
          text (try
                 (slurp (fs/file article) :encoding "UTF-8")
                 (catch java.io.IOException e
                   (throw (ex-info "Could not read article transcript"
                                   {:path (str article)}
                                   e))))]
      (when (str/blank? text)
        (throw (ex-info "Article transcript is blank" {:path (str article)})))
      {:title (fs/strip-ext (fs/file-name article))
       :text text})))

(def folder-spec
  {:folder {:desc "Folder path to process"
            :require true
            :no-doc true
            :validate fs/directory?}
   :category        {:desc (str "Article subject category " (lesson-options/supported-values-desc audio-instructions/supported-categories))
                     :require false
                     :validate audio-instructions/supported-category?}
   :classifier  {:desc "Article classifier to use (typesafe, openai)"
                 :require false
                 :default "openai"
                 :validate #(contains? lesson-options/supported-classifiers %)}
   :course-id    {:desc "LingQ course ID to assign the lesson to"
                  :require false
                  :default nil
                  :validate lesson-options/positive-course-id?}
   :description  {:desc "Override the generated Japanese description (1–200 characters)"
                  :require false
                  :coerce :string
                  :validate desc/valid-description?}
   :dry-run      {:desc "Assess article category and difficulty without creating a lesson"
                  :require false
                  :default false
                  :validate boolean?}
   :generate-image  {:desc "Generate a cover image if the folder has none"
                     :require false
                     :default false
                     :validate boolean?}
   :jlpt-level  {:desc "JLPT level (N5-N1, above N1)"
                 :require false
                 :default nil
                 :coerce str/upper-case
                 :validate #(contains? lesson-options/choice->difficulty %)}
   :voice        {:desc (str "Voice to use " (lesson-options/supported-values-desc tts/voices))
                  :require false
                  :validate tts/supported-voice?}})

(def folder-doc
  "Create a private Japanese LingQ lesson from a folder containing a transcript and an optional cover image. With --generate-image, a cover is generated and saved in the folder if it has none.

    <folder> must contain exactly one .md or .txt file and at most one .jpg, .jpeg, or .png file.")

(defn- fail!
  [msg]
  (binding [*out* *err*]
    (println (str "Error: " msg)))
  (System/exit 1))

(defn- read-cover-image!
  [folder]
  (when-let [image-path (find-cover-image! folder)]
    (try
      (fs/read-all-bytes image-path)
      (catch java.io.IOException e
        (throw (ex-info "Could not read cover image " {:image-path image-path} e))))))

(defn- generate-cover!
  "Generates a cover image from the text, saves it in the folder and returns its bytes."
  [folder title text]
  (println "Generating cover image...")
  (let [bytes' (image/generate! text)]
    (try
      (fs/write-bytes (fs/path folder (str title ".png")) bytes')
      (catch java.io.IOException e
        (throw (ex-info "Could not write cover image" {:title title :folder folder} e)))
      bytes')))

(defn- resolve-cover!
  "Returns the folder's cover bytes, generating a cover if requested and none exists."
  [{:keys [folder generate-image]} title text]
  (or (read-cover-image! folder)
      (when generate-image
        (generate-cover! folder title text))))

(defn- create-lesson!
  [{:keys [folder voice course-id jlpt-level category classifier dry-run description]
    :or {classifier "openai"}
    :as opts}]
  (let [{:keys [title text]} (read-article! folder)
        classification (when-not (and category jlpt-level)
                         (case classifier
                           "typesafe" (typesafe-article-classifier/article-text->classification! text)
                           "openai" (openai-article-classifier/article-text->classification! text)))
        difficulty (or (lesson-options/choice->difficulty jlpt-level) (lesson-options/choice->difficulty (:jlpt-level classification)))
        category (or category (:category classification))
        description (desc/resolve-description! description text dry-run)]
    (lesson-options/print-assessment! title description category difficulty)
    (when-not dry-run
      (let [course-id (or course-id
                          (lesson-options/resolve-course-id
                           category
                           (:results (lingq/get-my-collections "ja"))))
            image (resolve-cover! opts title text)
            audio (lesson/create-audio! (str title "\n\n" text)
                                        {:title title :category category :voice voice})]
        (lingq/create-lesson {:title title :text text :image image :audio audio :course-id course-id :status "private" :level (:lingq-level difficulty) :description description})))))

(defn folder
  [{:keys [opts]}]
  (try
    (create-lesson! opts)
    (catch clojure.lang.ExceptionInfo e
      (fail! (str (ex-message e) " " (pr-str (ex-data e)))))))
