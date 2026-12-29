(ns lingq-lesson.text-to-speech-test
  (:require
   [clojure.string :as str]
   [clojure.test :refer [deftest is testing]]
   [hato.client :as hc]
   [lingq-lesson.audio :as audio]
   [lingq-lesson.azure :as azure]
   [lingq-lesson.azure.text-to-speech :as tts]))

(defn- narrate!
  "Runs text-to-speech! with mocked services, answering each request with respond."
  [respond text opts]
  (with-redefs [azure/speech-key (constantly "test-key")
                azure/speech-region (constantly "westus2")
                audio/require-ffmpeg! (constantly nil)
                audio/join-pcm (partial mapv #(String. ^bytes % "UTF-8"))
                audio/pcm->mp3! (fn [pcm] [:mp3 pcm])
                hc/post respond]
    (tts/text-to-speech! text opts)))

(defn- audio-response [audio]
  {:status 200 :headers {} :body (.getBytes ^String audio "UTF-8")})

(defn- narrated-text [request-body]
  (second (re-find #"(?s)<voice[^>]*>(.*)</voice>" request-body)))

(deftest text-to-speech-posts-ssml-to-azure
  (let [request (atom nil)]
    (is (= [:mp3 ["pcm"]]
           (narrate! (fn [url opts]
                       (reset! request {:url url :opts opts})
                       (audio-response "pcm"))
                     "本文です。" {:voice "masaru"})))
    (is (= "https://westus2.tts.speech.microsoft.com/cognitiveservices/v1" (:url @request)))
    (is (= {:headers {"ocp-apim-subscription-key" "test-key"
                      "content-type" "application/ssml+xml"
                      "x-microsoft-outputformat" "raw-24khz-16bit-mono-pcm"
                      "user-agent" "lingq-lesson"}
            :as :byte-array
            :timeout 120000
            :throw-exceptions false}
           (dissoc (:opts @request) :body)))
    (is (= (str "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"ja-JP\">"
                "<voice name=\"ja-JP-Masaru:DragonHDLatestNeural\">本文です。</voice></speak>")
           (get-in @request [:opts :body])))))

(deftest text-to-speech-prepares-the-narrated-text
  (let [narrated (atom nil)
        respond (fn [_ opts]
                  (reset! narrated (narrated-text (:body opts)))
                  (audio-response "pcm"))]
    (testing "escapes XML"
      (narrate! respond "A&B <C> です。" {:voice "nanami"})
      (is (= "A&amp;B &lt;C&gt; です。" @narrated)))
    (testing "removes readings"
      (narrate! respond "鞭（むち）です。" {:voice "nanami"})
      (is (= "鞭です。" @narrated)))))

(deftest text-to-speech-narrates-every-chunk-in-order
  (let [sentences (mapv #(str % (apply str (repeat 1000 "あ")) "。") ["一" "二" "三"])
        narrated (atom [])]
    (is (= [:mp3 ["一" "二" "三"]]
           (narrate! (fn [_ opts]
                       (let [text (narrated-text (:body opts))]
                         (swap! narrated conj text)
                         (audio-response (subs text 0 1))))
                     (str/join sentences) {:voice "nanami"})))
    (is (= sentences @narrated))))

(deftest text-to-speech-reports-errors-without-the-key
  (let [error (try
                (narrate! (constantly {:status 401 :headers {} :body (byte-array 0)})
                          "本文です。" {:voice "nanami"})
                (catch clojure.lang.ExceptionInfo e e))]
    (is (= "Azure Speech returned status 401. Check that AZURE_SPEECH_KEY is valid for AZURE_SPEECH_REGION."
           (ex-message error)))
    (is (= "[REDACTED]"
           (get-in (ex-data error) [:response :opts :headers "ocp-apim-subscription-key"])))
    (is (not (str/includes? (pr-str (ex-data error)) "test-key")))))

(deftest text-to-speech-reports-connection-failures
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"Azure Speech request failed"
                        (narrate! (fn [& _] (throw (java.io.IOException. "timeout")))
                                  "本文です。" {:voice "nanami"}))))

(deftest text-to-speech-checks-setup-before-requesting-audio
  (doseq [[speech-key region message] [[nil "westus2" #"AZURE_SPEECH_KEY is not set"]
                                       ["test-key" " " #"AZURE_SPEECH_REGION is not set"]
                                       ["test-key" "westus2" #"ffmpeg not found"]]]
    (let [requests (atom 0)]
      (with-redefs [azure/speech-key (constantly speech-key)
                    azure/speech-region (constantly region)
                    audio/require-ffmpeg! #(throw (ex-info "ffmpeg not found." {}))
                    hc/post (fn [& _] (swap! requests inc))]
        (is (thrown-with-msg? clojure.lang.ExceptionInfo message
                              (tts/text-to-speech! "本文です。" {:voice "nanami"})))
        (is (zero? @requests))))))

(deftest supported-voices
  (is (= #{"masaru" "nanami"} tts/voices))
  (is (tts/supported-voice? "nanami"))
  (is (not (tts/supported-voice? "nova"))))
