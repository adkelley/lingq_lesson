(ns test-runner
  (:require
   [clojure.test :as test]
   [lingq-lesson.narration-test]
   [lingq-lesson.audio-test]
   [lingq-lesson.text-to-speech-test]
   [lingq-lesson.courses-cmd-test]
   [lingq-lesson.lessons-cmd-test]
   [lingq-lesson.merge-cmd-test]
   [lingq-lesson.patch-cmd-test]
   [lingq-lesson.delete-cmd-test]
   [lingq-lesson.folder-cmd-test]
   [lingq-lesson.core-test]
   [lingq-lesson.difficulty-classifier-test]
   [lingq-lesson.lingq-test]
   [lingq-lesson.openai-test]
   [lingq-lesson.typesafe-test]
   [lingq-lesson.parser-test]
   [lingq-lesson.category-classifier-test]
   [lingq-lesson.image-test]))

(defn run []
  (let [{:keys [fail error]} (test/run-tests 'lingq-lesson.narration-test
                                             'lingq-lesson.audio-test
                                             'lingq-lesson.text-to-speech-test
                                             'lingq-lesson.courses-cmd-test
                                             'lingq-lesson.lessons-cmd-test
                                             'lingq-lesson.merge-cmd-test
                                             'lingq-lesson.patch-cmd-test
                                             'lingq-lesson.delete-cmd-test
                                             'lingq-lesson.folder-cmd-test
                                             'lingq-lesson.core-test
                                             'lingq-lesson.difficulty-classifier-test
                                             'lingq-lesson.lingq-test
                                             'lingq-lesson.openai-test
                                             'lingq-lesson.typesafe-test
                                             'lingq-lesson.parser-test
                                             'lingq-lesson.category-classifier-test
                                             'lingq-lesson.image-test)]
    (when (pos? (+ fail error))
      (System/exit 1))))
