(ns lingq-lesson.openai.text-to-speech
  (:require
   [clojure.string :as str]
   [lingq-lesson.openai :as openai]
   [hato.client :as hc]
   [lingq-lesson.api :as api]
   [lingq-lesson.audio :as audio]
   [lingq-lesson.audio-instructions :as audio-instructions]))

(def voices #{"alloy" "echo" "nova" "onyx" "shimmer"})

(defn supported-voice?
  [voice]
  (contains? voices voice))

(def ^:private model "gpt-4o-mini-tts")

(def ^:private max-chunk-chars 300)

(def ^:private sentence-end
  #"(?<=\n)(?!\n)|(?<=[。！？!?])(?![。！？!?」』）)\n])|(?<=[。！？!?][」』）)])(?![」』）)と\n])")

(def default-tts-opts {:model model
                       :voice "alloy"
                       :category "other"})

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

(defn- request-speech!
  "Returns PCM narration of the text."
  [text {:keys [model voice category]}]
  (let [headers (api/request-headers (openai/api-key) "application/json")
        response
        (try
          (hc/post openai/speech-url
                   {:headers headers
                    :body (api/encode {:model model
                                       :input text
                                       :voice voice
                                       :response_format "pcm"
                                       :instructions (audio-instructions/for-category category)})
                    :as :byte-array
                    :throw-exceptions false})
          (catch Exception e
            (throw (ex-info "OpenAI audio speech request failed."
                            {:error (.getMessage e)}
                            e))))
        {:keys [body status]} response]
    (when-not (<= 200 status 299)
      (api/throw-response-error (assoc response :body (api/body->string body))
                                headers openai/status-message))
    body))

(defn text-to-speech!
  "Returns MP3 narration of the text.
  Narrates in chunks because the model can drop the end of longer input."
  [text opts]
  (openai/require-api-key)
  (audio/require-ffmpeg!)
  (let [request-opts (merge default-tts-opts opts)]
    (->> (text->chunks max-chunk-chars text)
         (remove str/blank?)
         (mapv #(request-speech! (str/trim %) request-opts))
         audio/join-pcm
         audio/pcm->mp3!)))
