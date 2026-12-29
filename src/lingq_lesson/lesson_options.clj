(ns lingq-lesson.lesson-options
  (:require [clojure.string :as str]))

(def supported-classifiers #{"typesafe" "openai"})

(def supported-categories
  #{"society" "politics" "business" "sports" "international" "regional" "science-technology"
    "culture" "lifestyle" "education-careers" "health" "weather" "other"})

(defn supported-category?
  [category]
  (contains? supported-categories category))

(defn print-assessment!
  [title description category difficulty]
  (println (format "Title: %s" title))
  (println (format "Description: %s" (or description "Will be generated on import")))
  (println (format "Category: %s" category))
  (println (format "Lingq Level: %s" (:lingq-level difficulty)))
  (println (format "JLPT Level: %s" (:jlpt-level difficulty))))

(defn positive-course-id?
  [value]
  (try
    (pos? (Long/parseLong (str value)))
    (catch NumberFormatException _
      false)))

(defn resolve-course-id
  [category collections]
  (let [normalized-collections (map #(update % :title str/lower-case) collections)
        course-title (get {"science-technology" "science & technology"
                           "education-careers" "education & careers"}
                          category
                          category)
        matches (filter #(= course-title (:title %)) normalized-collections)
        candidates (if (= 1 (count matches))
                     matches
                     (filter #(= "quick imports" (:title %)) normalized-collections))]
    (if (= 1 (count candidates))
      (:id (first candidates))
      (throw (ex-info "Could not select a unique Quick Imports course"
                      {:category category :fallback-matches (count candidates)})))))

(defn supported-values-desc
  [values]
  (str "(" (str/join ", " (sort values)) ")"))

(def choice->difficulty
  {"N5"       {:jlpt-level "N5" :lingq-level 1}
   "N4"       {:jlpt-level "N4" :lingq-level 2}
   "N3"       {:jlpt-level "N3" :lingq-level 3}
   "N2"       {:jlpt-level "N2" :lingq-level 4}
   "N1"       {:jlpt-level "N1" :lingq-level 5}
   "ABOVE-N1" {:jlpt-level "Above N1" :lingq-level 6}})
