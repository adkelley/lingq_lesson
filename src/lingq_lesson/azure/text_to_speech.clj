(ns lingq-lesson.azure.text-to-speech
  (:require
   [clojure.string :as str]
   [hato.client :as hc]
   [lingq-lesson.api :as api]
   [lingq-lesson.audio :as audio]
   [lingq-lesson.azure :as azure]
   [lingq-lesson.narration :as narration]))

(def ^:private voice->azure-voice
  {"masaru" "ja-JP-Masaru:DragonHDLatestNeural"
   "nanami" "ja-JP-Nanami:DragonHDLatestNeural"})

(def voices (set (keys voice->azure-voice)))

(defn supported-voice?
  [voice]
  (contains? voices voice))

(def ^:private max-chunk-chars
  "Keeps each request well under the 10 minutes of audio at which Azure cuts off."
  1500)

(def ^:private request-timeout-ms 120000)

(defn- escape-xml
  "Escapes text for use inside an XML element."
  [text]
  (str/escape text {\& "&amp;" \< "&lt;" \> "&gt;"}))

(defn- ssml
  "Wraps text in an SSML document for the voice."
  [voice text]
  (str "<speak version=\"1.0\" xmlns=\"http://www.w3.org/2001/10/synthesis\" xml:lang=\"ja-JP\">"
       "<voice name=\"" (voice->azure-voice voice) "\">" (escape-xml text) "</voice></speak>"))

(defn- request-speech!
  "Returns PCM narration of the text."
  [voice text]
  (let [headers {"ocp-apim-subscription-key" (azure/speech-key)
                 "content-type" "application/ssml+xml"
                 "x-microsoft-outputformat" "raw-24khz-16bit-mono-pcm"
                 "user-agent" "lingq-lesson"}
        {:keys [body status] :as response}
        (try
          (hc/post (azure/speech-url)
                   {:headers headers
                    :body (ssml voice text)
                    :as :byte-array
                    :timeout request-timeout-ms
                    :throw-exceptions false})
          (catch Exception e
            (throw (ex-info "Azure Speech request failed."
                            {:error (ex-message e)}
                            e))))]
    (when-not (<= 200 status 299)
      (api/throw-response-error (dissoc response :body) headers azure/status-message))
    body))

(defn text-to-speech!
  "Returns MP3 narration of the text in the given voice."
  [text {:keys [voice]}]
  (azure/require-speech-config!)
  (audio/require-ffmpeg!)
  (->> (narration/remove-readings text)
       (narration/text->chunks max-chunk-chars)
       (remove str/blank?)
       (mapv #(request-speech! voice (str/trim %)))
       audio/join-pcm
       audio/pcm->mp3!))
