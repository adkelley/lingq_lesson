(ns lingq-lesson.category-classifier-test
  (:require [clojure.test :refer [deftest is]]
            [lingq-lesson.openai.category-classifier :as openai]
            [lingq-lesson.typesafe.category-classifier :as typesafe]
            [lingq-lesson.lesson-options :as lesson-options]))

(deftest providers-and-options-share-categories
  (let [choices (into {} (map (fn [{:keys [value description]}]
                                [(keyword value) description])
                              (:choices openai/category-question)))]
    (is (= choices (:criteria typesafe/category-question)))
    (is (= 13 (count choices)))
    (is (= (set (map name (keys choices))) lesson-options/supported-categories))
    (is (not (lesson-options/supported-category? "technology")))
    (is (= (:instructions openai/category-question)
           (:instructions typesafe/category-question)))))
