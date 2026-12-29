(ns lingq-lesson.narration
  (:require [clojure.string :as str]))

(def ^:private sentence-end
  #"(?<=\n)(?!\n)|(?<=[。！？!?])(?![。！？!?」』）)\n])|(?<=[。！？!?][」』）)])(?![」』）)と\n])")

(def ^:private reading
  #"(?<=\p{IsHan})[ 　]*[（(][ 　]*[\p{IsHiragana}ー]+[ 　]*[）)][ 　]*")

(defn remove-readings
  "Removes hiragana readings in parentheses that follow kanji, so they aren't read twice."
  [text]
  (str/replace text reading ""))

(defn text->chunks
  "Splits text at sentence ends into chunks of at most max-chars.
  A longer sentence becomes its own chunk. Joining the chunks restores the text."
  [max-chars text]
  (reduce (fn [chunks sentence]
            (let [candidate (str (peek chunks) sentence)]
              (if (and (seq chunks) (<= (count candidate) max-chars))
                (conj (pop chunks) candidate)
                (conj chunks sentence))))
          []
          (str/split text sentence-end)))
