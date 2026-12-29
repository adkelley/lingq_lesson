(ns lingq-lesson.narration-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [are deftest is testing]]
   [lingq-lesson.narration :as narration]))

(deftest remove-readings-drops-only-hiragana-after-kanji
  (are [text narrated] (= narrated (narration/remove-readings text))
    "３尉を 鞭 （ むち ） でたたいた" "３尉を 鞭でたたいた"
    "東京(とうきょう)で" "東京で"
    "容疑者（３６）（傷害容疑で逮捕）が" "容疑者（３６）（傷害容疑で逮捕）が"
    "会議（オンライン）で" "会議（オンライン）で"
    "陸自（陸上自衛隊）は" "陸自（陸上自衛隊）は"
    "カフェ（きっさてん）で" "カフェ（きっさてん）で"))

(deftest text->chunks-splits-at-sentence-ends
  (testing "groups sentences up to the limit"
    (is (= ["一。二。" "三。"] (narration/text->chunks 4 "一。二。三。"))))
  (testing "keeps closing quotes and quoted speech with their sentence"
    (is (= ["「はい。」" "次。"] (narration/text->chunks 1 "「はい。」次。")))
    (is (= ["「はい。」と言った。"] (narration/text->chunks 1 "「はい。」と言った。"))))
  (testing "keeps a sentence longer than the limit whole"
    (is (= ["短い。" "とても長い文です。" "短い。"]
           (narration/text->chunks 4 "短い。とても長い文です。短い。"))))
  (testing "restores the original text when joined"
    (let [text "題名\n\n一つ目の文です。「二つ目！？」\n三つ目"]
      (is (= text (str/join (narration/text->chunks 5 text)))))))
