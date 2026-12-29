(ns lingq-lesson.audio-test
  (:require
   [babashka.fs :as fs]
   [babashka.process :as process]
   [clojure.test :refer [deftest is]]
   [lingq-lesson.audio :as audio]))

(deftest join-pcm-separates-segments-with-silence
  (let [joined (vec (audio/join-pcm [(byte-array [1 2]) (byte-array [3 4])]))]
    (is (= [1 2] (take 2 joined)))
    (is (= [3 4] (take-last 2 joined)))
    (is (= 19200 (count (drop-last 2 (drop 2 joined)))))
    (is (every? zero? (drop-last 2 (drop 2 joined))))))

(deftest join-pcm-leaves-a-single-segment-unchanged
  (is (= [1 2] (vec (audio/join-pcm [(byte-array [1 2])])))))

(deftest require-ffmpeg-reports-a-missing-install
  (with-redefs [fs/which (constantly nil)]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"ffmpeg not found"
                          (audio/require-ffmpeg!)))))

(deftest pcm->mp3-reports-encoder-failures
  (with-redefs [process/shell (constantly {:exit 1 :out (byte-array 0) :err "bad input"})]
    (try
      (audio/pcm->mp3! (byte-array 2))
      (is false "Expected encoder error")
      (catch clojure.lang.ExceptionInfo e
        (is (= {:exit 1 :err "bad input"} (ex-data e)))))))
