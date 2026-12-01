(ns lingq-lesson.openai.image
  (:require [hato.client :as http]
            [lingq-lesson.api :as api]
            [lingq-lesson.openai :as openai]))

(def ^:private transcript-limit 4000)

(defn- request-body
  "Builds the image request for a transcript."
  [text]
  {:model "gpt-image-2.6-flare"
   :prompt (str "Create a cover illustration for a Japanese lesson. "
                "Do not include any text or lettering. "
                "Keep the main subject centered, with space around the edges. "
                "Base it on the following article:\n\n"
                (subs text 0 (min (count text) transcript-limit)))
   :size "1024x1024"
   :quality "medium"
   :output_format "png"})

(defn- response->bytes
  "Returns the decoded image from a response body."
  [body]
  (if-let [encoded (-> body api/decode :data first :b64_json)]
    (.decode (java.util.Base64/getDecoder) ^String encoded)
    (throw (ex-info "OpenAI returned no image data." {}))))

(defn generate!
  "Generates an image from the given text using the OpenAI API."
  [text]
  (openai/require-api-key)
  (let [headers (api/request-headers (openai/api-key) "application/json")
        response (http/post openai/images-url
                            {:headers headers
                             :body (api/encode (request-body text))
                             :throw-exceptions false})]
    (when-not (<= 200 (-> response :status) 299)
      (api/throw-response-error response headers openai/status-message))
    (response->bytes (:body response))))
