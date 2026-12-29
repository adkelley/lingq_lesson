(ns lingq-lesson.core-test
  (:require [babashka.cli :as cli]
            [babashka.fs :as fs]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.string :as str]
            [lingq-lesson.url-cmd :as url]
            [lingq-lesson.lesson :as lesson]
            [lingq-lesson.lesson-options :as lesson-options]
            [lingq-lesson.core :as core]
            [lingq-lesson.parser :as parser]
            [lingq-lesson.openai.description :as desc]
            [lingq-lesson.openai.article-classifier :as openai]
            [lingq-lesson.typesafe.article-classifier :as typesafe]
            [lingq-lesson.azure.text-to-speech :as tts]
            [lingq-lesson.lingq :as lingq]))

(use-fixtures :each
  (fn [run-test]
    (with-redefs [desc/generate! (constantly "湖の朝の風景。")]
      (run-test))))

(deftest classifier-dispatch-category-and-overrides
  (doseq [provider ["openai" "typesafe"]
          dry-run [true false]
          override-level [nil "N2"]]
    (let [calls (atom [])
          classify (fn [text]
                     (is (= "本文" text))
                     {:category "science-technology" :jlpt-level "N3"})]
      (with-redefs [parser/parse-article (fn [_ image options]
                                           (is (= "https://example.com/cover" image))
                                           (is (= (not dry-run) (:download-image? options)))
                                           {:title "Title" :text "本文"})
                    openai/article-text->classification! (fn [text] (swap! calls conj "openai") (classify text))
                    typesafe/article-text->classification! (fn [text] (swap! calls conj "typesafe") (classify text))
                    lingq/get-my-collections (fn [language]
                                               (is (= "ja" language))
                                               (swap! calls conj :collections)
                                               {:results [{:id 123 :title "Culture"}]})
                    tts/text-to-speech! (fn [text opts]
                                          (is (= "Title\n\n本文" text))
                                          (is (= {:voice "masaru"} opts))
                                          (swap! calls conj :audio) :audio)
                    lingq/create-lesson (fn [lesson]
                                          (is (= (if override-level 4 3) (:level lesson)))
                                          (is (= :audio (:audio lesson)))
                                          (is (= 123 (:course-id lesson)))
                                          (swap! calls conj :upload))]
        (let [output (with-out-str
                       (#'url/create-lesson! {:url "https://example.com/article"
                                              :image "https://example.com/cover"
                                              :classifier provider :dry-run dry-run
                                              :category "culture" :voice "masaru" :jlpt-level override-level}))]
          (is (= (cond-> (if override-level [] [provider])
                   (not dry-run) (into [:collections :audio :upload]))
                 @calls))
          (is (str/includes? output "Category: culture"))
          (is (str/includes? output (str "Lingq Level: " (if override-level 4 3))))
          (is (str/includes? output (str "JLPT Level: " (or override-level "N3"))))
          (when-not dry-run
            (is (< (str/index-of output "JLPT Level:")
                   (str/index-of output "Creating audio")))))))))

(deftest recommended-voices
  (doseq [category ["politics" "business" "sports"]]
    (is (= "masaru" (#'lesson/resolve-voice category))))
  (doseq [category ["culture" "science-technology" "other" nil]]
    (is (= "nanami" (#'lesson/resolve-voice category)))))

(deftest cli-selects-only-the-requested-classifier
  (doseq [[flags expected category level]
          [[[] "openai" "science-technology" 3]
           [["--classifier" "typesafe"] "typesafe" "health" 4]
           [["--classifier" "typesafe" "--jlpt-level" "n3"] "typesafe" "health" 3]
           [["--classifier" "openai"] "openai" "science-technology" 3]]]
    (testing (str "classifier flags: " flags)
      (let [calls (atom [])
            classify (fn [provider result text]
                       (swap! calls conj provider)
                       (is (= "本文" text))
                       result)]
        (with-redefs [parser/parse-article (fn [& _] {:title "Title" :text "本文"})
                      openai/article-text->classification!
                      (partial classify "openai"
                               {:category "science-technology" :jlpt-level "N3"})
                      typesafe/article-text->classification!
                      (partial classify "typesafe"
                               {:category "health" :jlpt-level "N2"})
                      tts/text-to-speech! (fn [& _] (throw (ex-info "Unexpected audio" {})))
                      lingq/create-lesson (fn [& _] (throw (ex-info "Unexpected upload" {})))]
          (let [output (with-out-str
                         (apply core/-main
                                (into ["url" "https://example.com/article" "--dry-run"] flags)))]
            (is (= [expected] @calls) "Only the selected provider should run, exactly once")
            (is (str/includes? output (str "Category: " category)))
            (is (str/includes? output (str "Lingq Level: " level)))))))))

(deftest cli-rejects-unknown-classifier-before-processing
  (let [errors (atom [])]
    (with-redefs [parser/parse-article (fn [& _] (throw (ex-info "Unexpected parsing" {})))
                  openai/article-text->classification! (fn [& _] (throw (ex-info "Unexpected OpenAI call" {})))
                  typesafe/article-text->classification! (fn [& _] (throw (ex-info "Unexpected TypeSafe call" {})))
                  url/url (fn [& _] (throw (ex-info "Unexpected command dispatch" {})))]
      (with-redefs-fn {#'core/dispatch-options (assoc @#'core/dispatch-options
                                                      :error-fn #(swap! errors conj %))}
        #(core/-main "url" "https://example.com/article" "--classifier" "unknown"))
      (is (seq @errors))
      (is (some #(str/includes? (:msg %) "classifier") @errors)))))

(deftest cli-rejects-other-course-languages
  (let [errors (atom [])]
    (with-redefs [lingq/get-my-collections
                  (fn [& _] (throw (ex-info "Unexpected LingQ call" {})))]
      (with-redefs-fn {#'core/dispatch-options
                       (assoc @#'core/dispatch-options :error-fn #(swap! errors conj %))}
        #(core/-main "courses" "fr"))
      (is (seq @errors)))))

(deftest resolves-category-course-id
  (doseq [[category title] [["culture" "Culture"]
                            ["politics" "POLITICS"]
                            ["health" "hEaLtH"]
                            ["science-technology" "Science & Technology"]
                            ["education-careers" "Education & Careers"]]]
    (testing (str category " matches " title " without requiring a fallback")
      (is (= 123 (lesson-options/resolve-course-id category [{:id 123 :title title}]))))))

(deftest resolves-fallback-course-id
  (doseq [collections [[{:id 1 :title "Politics"}]
                       [{:id 1 :title "Culture"} {:id 2 :title "CULTURE"}]]]
    (is (= 456 (lesson-options/resolve-course-id
                "culture"
                (conj collections {:id 456 :title "Quick Imports"}))))))

(deftest rejects-missing-or-ambiguous-fallback
  (doseq [[collections fallback-count]
          [[[] 0]
           [[{:id 1 :title "Politics"}] 0]
           [[{:id 1 :title "Culture"} {:id 2 :title "CULTURE"}] 0]
           [[{:id 3 :title "Quick Imports"}
             {:id 4 :title "QUICK IMPORTS"}] 2]]]
    (try
      (lesson-options/resolve-course-id "culture" collections)
      (is false "Expected course resolution to fail")
      (catch clojure.lang.ExceptionInfo e
        (is (= "Could not select a unique Quick Imports course" (ex-message e)))
        (is (= {:category "culture" :fallback-matches fallback-count}
               (ex-data e)))))))

(deftest url-course-selection-workflow
  (doseq [[label options expected-calls expected-id]
          [["classified category" {} [:collections :audio :upload] 123]
           ["category override" {:category "culture"} [:collections :audio :upload] 456]
           ["fallback" {:category "weather"} [:collections :audio :upload] 789]
           ["explicit course" {:course-id 999} [:audio :upload] 999]
           ["dry run" {:dry-run true} [] nil]]]
    (testing label
      (let [calls (atom [])]
        (with-redefs [parser/parse-article (fn [& _] {:title "Title" :text "本文"})
                      openai/article-text->classification!
                      (fn [_] {:category "science-technology" :jlpt-level "N3"})
                      typesafe/article-text->classification!
                      (fn [& _] (throw (AssertionError. "Unexpected TypeSafe call")))
                      lingq/get-my-collections
                      (fn [language]
                        (is (not (or (:course-id options) (:dry-run options)))
                            "Explicit courses and dry runs must skip collection lookup")
                        (is (= "ja" language))
                        (swap! calls conj :collections)
                        {:results [{:id 123 :title "Science & Technology"}
                                   {:id 456 :title "Culture"}
                                   {:id 789 :title "Quick Imports"}]})
                      tts/text-to-speech!
                      (fn [_ audio-options]
                        (is (= {:voice "nanami"} audio-options))
                        (swap! calls conj :audio)
                        :audio)
                      lingq/create-lesson
                      (fn [lesson]
                        (is (= expected-id (:course-id lesson)))
                        (is (= :audio (:audio lesson)))
                        (swap! calls conj :upload))]
          (with-out-str
            (#'url/create-lesson!
             (merge {:url "https://example.com/article" :classifier "openai"}
                    options)))
          (is (= expected-calls @calls)))))))

(deftest course-selection-failures-prevent-audio-and-upload
  (doseq [failure [:resolution :api]]
    (testing (name failure)
      (let [calls (atom [])
            api-error (ex-info "Collection lookup failed" {:status 503})]
        (with-redefs [parser/parse-article (fn [& _] {:title "Title" :text "本文"})
                      openai/article-text->classification!
                      (fn [_] {:category "culture" :jlpt-level "N3"})
                      typesafe/article-text->classification!
                      (fn [& _] (throw (AssertionError. "Unexpected TypeSafe call")))
                      lingq/get-my-collections
                      (fn [_]
                        (swap! calls conj :collections)
                        (if (= failure :api)
                          (throw api-error)
                          {:results []}))
                      tts/text-to-speech!
                      (fn [& _] (throw (AssertionError. "Unexpected audio generation")))
                      lingq/create-lesson
                      (fn [& _] (throw (AssertionError. "Unexpected upload")))]
          (with-out-str
            (try
              (#'url/create-lesson! {:url "https://example.com/article"
                                     :classifier "openai"})
              (is false "Expected course selection to fail")
              (catch clojure.lang.ExceptionInfo e
                (if (= failure :api)
                  (is (identical? api-error e))
                  (is (= {:category "culture" :fallback-matches 0}
                         (ex-data e)))))))
          (is (= [:collections] @calls)))))))

(deftest folder-command-accepts-a-positional-path
  (fs/with-temp-dir [dir {}]
    (let [path (str dir)
          entry (first (filter #(= ["folder"] (:cmds %)) @#'core/dispatch-table))
          parsed (cli/dispatch [(assoc entry :fn :opts)] ["folder" path]
                               {:error-fn (fn [error] (throw (ex-info "CLI parsing failed" error)))})]
      (is (= path (:folder parsed))))))

(deftest folder-command-parses-the-generate-image-flag
  (fs/with-temp-dir [dir {}]
    (let [entry (first (filter #(= ["folder"] (:cmds %)) @#'core/dispatch-table))
          parse (fn [& flags]
                  (cli/dispatch [(assoc entry :fn :opts)]
                                (into ["folder" (str dir)] flags)
                                @#'core/dispatch-options))]
      (is (false? (:generate-image (parse))))
      (is (true? (:generate-image (parse "--generate-image")))))))

(deftest folder-command-requires-a-path
  (let [entry (first (filter #(= ["folder"] (:cmds %)) @#'core/dispatch-table))
        error (try
                (cli/dispatch [(assoc entry :fn :opts)] ["folder"]
                              {:error-fn (fn [e] (throw (ex-info (:msg e) e)))})
                nil
                (catch clojure.lang.ExceptionInfo e (ex-data e)))]
    (is (= {:cause :require :option :folder}
           (select-keys error [:cause :option])))))

(deftest folder-command-uses-requested-voice
  (fs/with-temp-dir [dir {}]
    (let [voices (atom [])]
      (spit (str (fs/path dir "article.md")) "湖の朝です。" :encoding "UTF-8")
      (with-redefs [openai/article-text->classification! (constantly {:category "culture" :jlpt-level "N3"})
                    lingq/get-my-collections (constantly {:results [{:id 123 :title "Culture"}]})
                    tts/text-to-speech! (fn [_ opts]
                                          (swap! voices conj (:voice opts))
                                          :audio)
                    lingq/create-lesson (constantly :lesson)]
        (core/-main "folder" (str dir) "--voice" "masaru")
        (is (= ["masaru"] @voices))))))

(deftest folder-command-imports-into-the-requested-course
  (fs/with-temp-dir [dir {}]
    (let [lessons (atom [])]
      (spit (str (fs/path dir "article.md")) "湖の朝です。" :encoding "UTF-8")
      (with-redefs [openai/article-text->classification! (constantly {:category "culture" :jlpt-level "N3"})
                    tts/text-to-speech! (constantly :audio)
                    lingq/create-lesson (fn [lesson] (swap! lessons conj lesson))]
        (core/-main "folder" (str dir) "--course-id" "123")
        (is (= ["123"] (mapv #(str (:course-id %)) @lessons)))))))

(deftest folder-command-uses-requested-jlpt-level
  (fs/with-temp-dir [dir {}]
    (let [levels (atom [])]
      (spit (str (fs/path dir "article.md")) "湖の朝です。" :encoding "UTF-8")
      (with-redefs [openai/article-text->classification! (constantly {:category "culture" :jlpt-level "N3"})
                    lingq/get-my-collections (constantly {:results [{:id 123 :title "Culture"}]})
                    tts/text-to-speech! (constantly :audio)
                    lingq/create-lesson (fn [lesson] (swap! levels conj (:level lesson)))]
        (core/-main "folder" (str dir) "--jlpt-level" "n3")
        (is (= [3] @levels))))))

(deftest above-n1-override-maps-to-lingq-level-six
  (doseq [[command source] [["folder" "."] ["url" "https://example.com/article"]]]
    (testing command
      (let [entry (first (filter #(= [command] (:cmds %)) @#'core/dispatch-table))
            opts (cli/dispatch [(assoc entry :fn :opts)] [command source "--jlpt-level" "above-n1"]
                               {:error-fn (fn [e] (throw (ex-info (:msg e) e)))})]
        (is (= 6 (:lingq-level (lesson-options/choice->difficulty (:jlpt-level opts)))))))))

(deftest above-n1-classification-maps-to-lingq-level-six
  (with-redefs [parser/parse-article (fn [& _] {:title "Title" :text "本文"})
                openai/article-text->classification!
                (constantly {:category "culture" :jlpt-level "ABOVE-N1"})]
    (let [output (with-out-str
                   (core/-main "url" "https://example.com/article" "--dry-run" "--classifier" "openai"))]
      (is (str/includes? output "Lingq Level: 6")))))

(deftest folder-dry-run-reports-assessment-without-speech-or-import
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "湖の朝.md")) "朝の散歩です。" :encoding "UTF-8")
    (fs/create-file (fs/path dir "cover.png"))
    (let [calls (atom [])]
      (with-redefs [openai/article-text->classification! (fn [_]
                                                           (swap! calls conj :classify)
                                                           {:category "culture" :jlpt-level "N3"})
                    fs/read-all-bytes (fn [_] (swap! calls conj :read-cover))
                    lingq/get-my-collections (fn [_] (swap! calls conj :courses))
                    tts/text-to-speech! (fn [& _] (swap! calls conj :speech))
                    lingq/create-lesson (fn [_] (swap! calls conj :import))]
        (let [output (with-out-str (core/-main "folder" (str dir) "--dry-run"))]
          (is (= [:classify] @calls))
          (is (str/includes? output "JLPT Level: N3")))))))

(deftest folder-command-preserves-the-supplied-description
  (fs/with-temp-dir [dir {}]
    (let [description "朝の湖を歩いた記録。"
          descriptions (atom [])]
      (spit (str (fs/path dir "article.md")) "水面に山が映っていました。" :encoding "UTF-8")
      (with-redefs [openai/article-text->classification! (constantly {:category "culture" :jlpt-level "N3"})
                    lingq/get-my-collections (constantly {:results [{:id 123 :title "Culture"}]})
                    tts/text-to-speech! (constantly :audio)
                    lingq/create-lesson (fn [lesson] (swap! descriptions conj (:description lesson)))]
        (core/-main "folder" (str dir) "--description" description)
        (is (= [description] @descriptions))))))

(deftest folder-dry-run-uses-only-the-requested-typesafe-classifier
  (fs/with-temp-dir [dir {}]
    (let [text "体を動かすと元気になります。"
          inputs (atom [])]
      (spit (str (fs/path dir "article.md")) text :encoding "UTF-8")
      (with-redefs [openai/article-text->classification! (fn [_] (throw (AssertionError. "Unexpected OpenAI call")))
                    typesafe/article-text->classification! (fn [input]
                                                             (swap! inputs conj input)
                                                             {:category "health" :jlpt-level "N2"})]
        (let [output (with-out-str (core/-main "folder" (str dir) "--classifier" "typesafe" "--dry-run"))]
          (is (= [text] @inputs))
          (is (str/includes? output "Category: health"))
          (is (str/includes? output "JLPT Level: N2"))
          (is (str/includes? output "Lingq Level: 4")))))))

(deftest folder-dry-run-skips-classification-with-both-overrides
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "article.md")) "美術館を訪れました。" :encoding "UTF-8")
    (let [unexpected (fn [_] (throw (AssertionError. "Unexpected classification")))]
      (with-redefs [openai/article-text->classification! unexpected
                    typesafe/article-text->classification! unexpected]
        (let [output (with-out-str
                       (core/-main "folder" (str dir) "--category" "culture" "--jlpt-level" "n3" "--dry-run"))]
          (is (str/includes? output "Category: culture"))
          (is (str/includes? output "JLPT Level: N3"))
          (is (str/includes? output "Lingq Level: 3")))))))

(deftest description-preview-and-import
  (fs/with-temp-dir [dir {}]
    (spit (str (fs/path dir "article.md")) "本文")
    (doseq [[command source] [["url" "https://example.com/article"] ["folder" (str dir)]]
            supplied [nil "朝の散歩"]
            dry-run? [true false]]
      (testing (pr-str [command supplied dry-run?])
        (let [inputs (atom [])
              uploads (atom [])
              expected (or supplied (if dry-run? "Will be generated on import" "生成した説明"))
              args (cond-> [command source "--category" "culture" "--jlpt-level" "N3" "--course-id" "123"]
                     (and supplied (= command "folder")) (into ["--description" supplied])
                     dry-run? (conj "--dry-run"))]
          (with-redefs [parser/parse-article (constantly {:title "記事" :text "本文" :description supplied})
                        desc/generate! (fn [text] (swap! inputs conj text) "生成した説明")
                        tts/text-to-speech! (constantly :audio)
                        lingq/create-lesson (fn [lesson] (swap! uploads conj (:description lesson)))]
            (let [output (with-out-str (apply core/-main args))]
              (is (some #{(str "Description: " expected)} (str/split-lines output)))
              (is (= (if (or supplied dry-run?) [] ["本文"]) @inputs))
              (is (= (if dry-run? [] [expected]) @uploads)))))))))
