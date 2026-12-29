(ns lingq-lesson.text-to-speech-test
  (:require
   [cheshire.core :as json]
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [hato.client :as hc]
   [lingq-lesson.openai.text-to-speech :as tts]
   [lingq-lesson.audio :as audio]
   [lingq-lesson.audio-instructions :as audio-instructions]
   [lingq-lesson.openai :as openai]))

(defn- fake-mp3 [pcm]
  [:mp3 (String. ^bytes pcm "UTF-8")])

(deftest text-to-speech-posts-encoded-payload
  (let [request (atom nil)
        audio-bytes (.getBytes "audio-bytes" "UTF-8")]
    (with-redefs [openai/api-key (constantly "test-key")
                  openai/require-api-key (constantly nil)
                  audio/require-ffmpeg! (constantly nil)
                  audio/pcm->mp3! fake-mp3
                  hc/post (fn [url opts]
                            (reset! request {:url url
                                             :opts opts})
                            {:status 200
                             :headers {}
                             :body audio-bytes})]
      (is (= [:mp3 "audio-bytes"]
             (tts/text-to-speech! "lesson text" {:voice "nova"
                                                 :category "lifestyle"})))
      (is (= openai/speech-url (:url @request)))
      (is (= {:headers {"authorization" "Bearer test-key"
                        "content-type" "application/json"}
              :as :byte-array
              :throw-exceptions false}
             (dissoc (:opts @request) :body)))
      (is (= {:model "gpt-4o-mini-tts"
              :input "lesson text"
              :voice "nova"
              :response_format "pcm"
              :instructions audio-instructions/lifestyle}
             (json/decode (get-in @request [:opts :body]) keyword))))))

(deftest text-to-speech-uses-default-options
  (let [payload (atom nil)]
    (with-redefs [openai/api-key (constantly "test-key")
                  openai/require-api-key (constantly nil)
                  audio/require-ffmpeg! (constantly nil)
                  audio/pcm->mp3! fake-mp3
                  hc/post (fn [_ opts]
                            (reset! payload (json/decode (:body opts) keyword))
                            {:status 200
                             :headers {}
                             :body (.getBytes "audio-bytes" "UTF-8")})]
      (tts/text-to-speech! "lesson text" {})
      (is (= "alloy" (:voice @payload)))
      (is (= "pcm" (:response_format @payload)))
      (is (= audio-instructions/newscaster (:instructions @payload))))))

(deftest text-to-speech-throws-response-errors
  (with-redefs [openai/api-key (constantly "test-key")
                openai/require-api-key (constantly nil)
                audio/require-ffmpeg! (constantly nil)
                audio/pcm->mp3! fake-mp3
                hc/post (fn [_ _]
                          {:status 400
                           :headers {}
                           :body (.getBytes "{\"error\":{\"message\":\"bad request\"}}" "UTF-8")})]
    (try
      (tts/text-to-speech! "lesson text" {})
      (is false "Expected OpenAI response error")
      (catch clojure.lang.ExceptionInfo e
        (is (= "OpenAI returned status 400. bad request"
               (ex-message e)))
        (is (= "bad request"
               (get-in (ex-data e) [:body :error :message])))))))

(deftest text->chunks-splits-at-sentence-ends
  (testing "groups sentences up to the limit"
    (is (= ["一。二。" "三。"] (tts/text->chunks 4 "一。二。三。"))))
  (testing "keeps closing quotes and quoted speech with their sentence"
    (is (= ["「はい。」" "次。"] (tts/text->chunks 1 "「はい。」次。")))
    (is (= ["「はい。」と言った。"] (tts/text->chunks 1 "「はい。」と言った。"))))
  (testing "keeps a sentence longer than the limit whole"
    (is (= ["短い。" "とても長い文です。" "短い。"]
           (tts/text->chunks 4 "短い。とても長い文です。短い。"))))
  (testing "restores the original text when joined"
    (let [text "題名\n\n一つ目の文です。「二つ目！？」\n三つ目"]
      (is (= text (str/join (tts/text->chunks 5 text)))))))

(deftest text-to-speech-narrates-every-chunk-in-order
  (let [inputs (atom [])
        sentences (mapv #(str % (apply str (repeat 200 "あ")) "。") ["一" "二" "三"])]
    (with-redefs [openai/api-key (constantly "test-key")
                  openai/require-api-key (constantly nil)
                  audio/require-ffmpeg! (constantly nil)
                  audio/join-pcm (partial mapv #(String. ^bytes % "UTF-8"))
                  audio/pcm->mp3! identity
                  hc/post (fn [_ opts]
                            (let [input (:input (json/decode (:body opts) keyword))]
                              (swap! inputs conj input)
                              {:status 200 :headers {} :body (.getBytes (subs input 0 1) "UTF-8")}))]
      (is (= ["一" "二" "三"] (tts/text-to-speech! (str/join sentences) {})))
      (is (= sentences @inputs)))))

(deftest text-to-speech-requires-ffmpeg-before-requesting-audio
  (let [requests (atom 0)]
    (with-redefs [openai/require-api-key (constantly nil)
                  audio/require-ffmpeg! #(throw (ex-info "ffmpeg not found." {}))
                  hc/post (fn [& _] (swap! requests inc))]
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"ffmpeg not found"
                            (tts/text-to-speech! "lesson text" {})))
      (is (zero? @requests)))))
