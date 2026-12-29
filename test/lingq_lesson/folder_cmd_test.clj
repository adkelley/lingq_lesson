(ns lingq-lesson.folder-cmd-test
  (:require [babashka.fs :as fs]
            [babashka.process :as process]
            [clojure.test :refer [deftest is use-fixtures]]
            [lingq-lesson.folder-cmd :as folder]
            [lingq-lesson.lingq :as lingq]
            [lingq-lesson.openai.description :as desc]
            [lingq-lesson.openai.article-classifier :as openai]
            [lingq-lesson.openai.image :as image]
            [lingq-lesson.azure.text-to-speech :as tts]))

(use-fixtures :each
  (fn [run-test]
    (with-redefs [desc/generate! (constantly "湖の朝の風景。")
                  openai/article-text->classification!
                  (constantly {:category "culture" :jlpt-level "N3"})
                  lingq/get-my-collections (constantly {:results [{:id 123 :title "Culture"}]})
                  image/generate! (fn [_] (throw (ex-info "Unexpected image generation" {})))]
      (run-test))))

(deftest folder-option-requires-an-existing-directory
  (fs/with-temp-dir [dir {}]
    (let [article (fs/path dir "article.md")
          valid? (get-in folder/folder-spec [:folder :validate])]
      (spit (str article) "朝の散歩です。")
      (is (valid? (str dir)))
      (is (not (valid? (str article))))
      (is (not (valid? (str (fs/path dir "missing"))))))))

(deftest reads-the-article-title-and-text-from-a-folder
  (fs/with-temp-dir [dir {}]
    (let [text "朝、湖まで歩きました。\n\n水面に山が映っていました。\n"]
      (spit (str (fs/path dir "湖の朝.md")) text :encoding "UTF-8")
      (is (= {:title "湖の朝" :text text}
             (select-keys (folder/read-article! (str dir)) [:title :text]))))))

(deftest finds-the-local-jpeg-cover
  (fs/with-temp-dir [dir {}]
    (let [cover (fs/create-file (fs/path dir "湖の朝.jpg"))]
      (is (= cover (fs/path (folder/find-cover-image! (str dir))))))))

(deftest a-directory-cannot-serve-as-the-cover-image
  (fs/with-temp-dir [dir {}]
    (fs/create-dir (fs/path dir "cover.jpg"))
    (is (nil? (folder/find-cover-image! (str dir))))))

(deftest finds-the-cover-alongside-an-image-named-directory
  (fs/with-temp-dir [dir {}]
    (fs/create-dir (fs/path dir "archive.png"))
    (let [cover (fs/create-file (fs/path dir "cover.jpg"))]
      (is (= (str cover) (folder/find-cover-image! (str dir)))))))

(deftest folder-command-displays-help
  (let [{:keys [exit out err]} (process/shell {:continue true :out :string :err :string}
                                              "bb" "lingq" "folder" "--help")]
    (is (zero? exit) err)
    (is (re-find #"(?i)folder" out))))

(deftest folder-with-only-a-cover-requires-a-transcript
  (fs/with-temp-dir [dir {}]
    (fs/create-file (fs/path dir "cover.jpg"))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"(?i)(article|transcript|markdown|\.md|\.txt)"
                          (#'folder/create-lesson! {:folder (str dir)})))))

(deftest folder-narrates-the-title-and-transcript-without-a-cover
  (fs/with-temp-dir [dir {}]
    (let [text "朝の散歩です。\n\n湖が見えました。\n"
          spoken (atom [])]
      (spit (str (fs/path dir "article.md")) text :encoding "UTF-8")
      (with-redefs [tts/text-to-speech! (fn [input _opts]
                                          (swap! spoken conj input)
                                          :test-audio)
                    lingq/create-lesson (constantly :test-lesson)]
        (folder/folder {:opts {:folder (str dir)}})
        (is (= [(str "article\n\n" text)] @spoken))))))

(deftest finds-a-cover-with-the-jpeg-extension
  (fs/with-temp-dir [dir {}]
    (let [cover (fs/create-file (fs/path dir "cover.jpeg"))]
      (is (= (str cover) (folder/find-cover-image! (str dir)))))))

(deftest folder-imports-the-transcript-and-generated-audio-as-a-private-lesson
  (fs/with-temp-dir [dir {}]
    (let [text "湖のほとりを歩きました。"
          lessons (atom [])]
      (spit (str (fs/path dir "article.md")) text :encoding "UTF-8")
      (with-redefs [tts/text-to-speech! (constantly :generated-audio)
                    lingq/create-lesson (fn [lesson] (swap! lessons conj lesson))]
        (folder/folder {:opts {:folder (str dir)}})
        (is (= [{:text text :audio :generated-audio :status "private" :description "湖の朝の風景。"}]
               (mapv #(select-keys % [:text :audio :status :description]) @lessons)))))))

(deftest folder-imports-the-local-cover-bytes
  (fs/with-temp-dir [dir {}]
    (let [png (.decode (java.util.Base64/getDecoder)
                       "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=")
          lesson (atom nil)]
      (spit (str (fs/path dir "article.md")) "朝の湖です。" :encoding "UTF-8")
      (fs/write-bytes (fs/path dir "湖.png") png)
      (with-redefs [tts/text-to-speech! (constantly :generated-audio)
                    lingq/create-lesson (fn [payload] (reset! lesson payload))]
        (folder/folder {:opts {:folder (str dir)}})
        (is (bytes? (:image @lesson)))
        (is (= (seq png) (seq (:image @lesson))))))))

(deftest folder-uses-the-transcript-filename-as-the-lesson-title
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "湖の朝.md")) "静かな朝です。" :encoding "UTF-8")
    (let [lesson (atom nil)]
      (with-redefs [tts/text-to-speech! (constantly :generated-audio)
                    lingq/create-lesson (fn [payload] (reset! lesson payload))]
        (folder/folder {:opts {:folder (str dir)}})
        (is (= "湖の朝" (:title @lesson)))))))

(deftest unreadable-cover-reports-its-path-and-stops-import
  (fs/with-temp-dir [dir {}]
    (let [cover (fs/create-file (fs/path dir "cover.jpg"))
          failure (java.io.IOException. "Permission denied")
          imports (atom 0)]
      (spit (str (fs/path dir "article.md")) "朝の湖です。" :encoding "UTF-8")
      (with-redefs [fs/read-all-bytes (fn [_] (throw failure))
                    tts/text-to-speech! (constantly :generated-audio)
                    lingq/create-lesson (fn [_] (swap! imports inc))]
        (let [error (try
                      (#'folder/create-lesson! {:folder (str dir)})
                      nil
                      (catch Exception e e))]
          (is (instance? clojure.lang.ExceptionInfo error))
          (is (some #(= (str cover) (str %)) (vals (ex-data error))))
          (is (identical? failure (ex-cause error)))
          (is (zero? @imports)))))))

(deftest blank-transcript-is-rejected-before-speech-or-import
  (fs/with-temp-dir [dir {}]
    (let [calls (atom [])]
      (spit (str (fs/path dir "article.md")) "  \n\n" :encoding "UTF-8")
      (with-redefs [tts/text-to-speech! (fn [_ _] (swap! calls conj :speech))
                    lingq/create-lesson (fn [_] (swap! calls conj :import))]
        (is (thrown? clojure.lang.ExceptionInfo
                     (#'folder/create-lesson! {:folder (str dir)})))
        (is (empty? @calls))))))

(deftest multiple-transcripts-are-reported
  (fs/with-temp-dir [dir {}]
    (let [paths (mapv #(str (fs/create-file (fs/path dir %))) ["article.md" "draft.txt"])
          error (try
                  (folder/read-article! dir)
                  nil
                  (catch clojure.lang.ExceptionInfo e e))]
      (is (= (set paths) (set (:found (ex-data error))))))))

(deftest unreadable-transcript-reports-its-path-and-cause
  (fs/with-temp-dir [dir {}]
    (let [path (fs/create-file (fs/path dir "article.md"))
          failure (java.io.IOException. "Permission denied")
          error (with-redefs [slurp (fn [& _] (throw failure))]
                  (try
                    (folder/read-article! dir)
                    nil
                    (catch Exception e e)))]
      (is (= (str path) (:path (ex-data error))))
      (is (identical? failure (ex-cause error))))))

(deftest multiple-cover-images-are-reported
  (fs/with-temp-dir [dir {}]
    (let [paths (mapv #(str (fs/create-file (fs/path dir %))) ["cover.jpg" "photo.png"])
          error (try
                  (folder/find-cover-image! dir)
                  nil
                  (catch clojure.lang.ExceptionInfo e e))]
      (is (= (set paths) (set (:found (ex-data error))))))))

(deftest folder-uses-the-voice-for-the-classified-category
  (fs/with-temp-dir [dir {}]
    (let [voices (atom [])]
      (spit (str (fs/path dir "article.md")) "美術館を訪れました。" :encoding "UTF-8")
      (with-redefs [openai/article-text->classification! (constantly {:category "politics" :jlpt-level "N3"})
                    lingq/get-my-collections (constantly {:results [{:id 123 :title "Politics"}]})
                    tts/text-to-speech! (fn [_ opts]
                                          (swap! voices conj (:voice opts))
                                          :audio)
                    lingq/create-lesson (constantly :lesson)]
        (folder/folder {:opts {:folder (str dir)}})
        (is (= ["masaru"] @voices))))))

(deftest finds-a-jpeg-cover-with-an-uppercase-extension
  (fs/with-temp-dir [dir {}]
    (let [cover (fs/create-file (fs/path dir "IMG_1234.JPG"))]
      (is (= (str cover) (folder/find-cover-image! (str dir)))))))

(deftest reads-transcripts-with-uppercase-extensions
  (doseq [filename ["Lake.MD" "Lake.TXT"]]
    (fs/with-temp-dir [dir {}]
      (spit (str (fs/path dir filename)) "朝の湖です。" :encoding "UTF-8")
      (is (= {:title "Lake" :text "朝の湖です。"}
             (select-keys (folder/read-article! dir) [:title :text]))
          filename))))

(defn- file-names [dir]
  (set (map fs/file-name (fs/list-dir dir))))

(defn- import-folder!
  "Imports the folder with mocked services and returns the calls they received."
  [opts]
  (let [calls (atom {:generated [] :spoken [] :lessons []})]
    (with-redefs [image/generate! (fn [text]
                                    (swap! calls update :generated conj text)
                                    (.getBytes "generated-cover" "UTF-8"))
                  tts/text-to-speech! (fn [input _]
                                        (swap! calls update :spoken conj input)
                                        :audio)
                  lingq/create-lesson (fn [lesson]
                                        (swap! calls update :lessons conj lesson))]
      (with-out-str (#'folder/create-lesson! opts)))
    @calls))

(defn- cover-text [calls]
  (some-> calls :lessons first :image (String. "UTF-8")))

(deftest generate-image-saves-and-imports-a-missing-cover
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "湖の朝.md")) "静かな朝です。" :encoding "UTF-8")
    (let [calls (import-folder! {:folder (str dir) :generate-image true})]
      (is (= ["静かな朝です。"] (:generated calls)))
      (is (= #{"湖の朝.md" "湖の朝.png"} (file-names dir)))
      (is (= "generated-cover" (slurp (str (fs/path dir "湖の朝.png")))))
      (is (= "generated-cover" (cover-text calls))))))

(deftest generate-image-reuses-the-saved-cover-on-the-next-import
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "article.md")) "朝の湖です。" :encoding "UTF-8")
    (let [opts {:folder (str dir) :generate-image true}
          _ (import-folder! opts)
          calls (import-folder! opts)]
      (is (empty? (:generated calls)))
      (is (= "generated-cover" (cover-text calls))))))

(deftest generate-image-keeps-an-existing-cover
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "article.md")) "朝の湖です。" :encoding "UTF-8")
    (spit (str (fs/path dir "cover.jpg")) "existing-cover")
    (let [calls (import-folder! {:folder (str dir) :generate-image true})]
      (is (empty? (:generated calls)))
      (is (= #{"article.md" "cover.jpg"} (file-names dir)))
      (is (= "existing-cover" (cover-text calls))))))

(deftest folder-without-generate-image-imports-no-cover
  (doseq [opts [{} {:generate-image false}]]
    (fs/with-temp-dir [dir {}]
      (spit (str (fs/path dir "article.md")) "朝の湖です。" :encoding "UTF-8")
      (let [calls (import-folder! (assoc opts :folder (str dir)))]
        (is (empty? (:generated calls)) (pr-str opts))
        (is (= #{"article.md"} (file-names dir)) (pr-str opts))
        (is (= 1 (count (:lessons calls))) (pr-str opts))
        (is (nil? (cover-text calls)) (pr-str opts))))))

(deftest folder-dry-run-never-generates-an-image
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "article.md")) "朝の湖です。" :encoding "UTF-8")
    (let [calls (import-folder! {:folder (str dir) :generate-image true :dry-run true})]
      (is (= {:generated [] :spoken [] :lessons []} calls))
      (is (= #{"article.md"} (file-names dir))))))

(deftest failed-image-generation-stops-before-speech-and-import
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "article.md")) "朝の湖です。" :encoding "UTF-8")
    (let [failure (ex-info "OpenAI returned no image data." {})
          calls (atom [])]
      (with-redefs [image/generate! (fn [_] (throw failure))
                    tts/text-to-speech! (fn [_ _] (swap! calls conj :speech))
                    lingq/create-lesson (fn [_] (swap! calls conj :import))]
        (let [error (try
                      (with-out-str
                        (#'folder/create-lesson! {:folder (str dir) :generate-image true}))
                      nil
                      (catch clojure.lang.ExceptionInfo e e))]
          (is (identical? failure error))
          (is (empty? @calls))
          (is (= #{"article.md"} (file-names dir))))))))

(deftest unwritable-cover-reports-its-folder-and-stops-import
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "article.md")) "朝の湖です。" :encoding "UTF-8")
    (let [failure (java.io.IOException. "Permission denied")
          error (with-redefs [fs/write-bytes (fn [& _] (throw failure))]
                  (try
                    (import-folder! {:folder (str dir) :generate-image true})
                    nil
                    (catch clojure.lang.ExceptionInfo e e)))]
      (is (= {:title "article" :folder (str dir)} (ex-data error)))
      (is (identical? failure (ex-cause error))))))
