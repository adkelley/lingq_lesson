(ns lingq-lesson.azure
  (:require [clojure.string :as str]))

(defn speech-key [] (System/getenv "AZURE_SPEECH_KEY"))

(defn speech-region [] (System/getenv "AZURE_SPEECH_REGION"))

(defn speech-url []
  (format "https://%s.tts.speech.microsoft.com/cognitiveservices/v1" (speech-region)))

(defn require-speech-config!
  "Throws unless the Azure Speech key and region are set."
  []
  (when (str/blank? (speech-key))
    (throw (ex-info "AZURE_SPEECH_KEY is not set." {})))
  (when (str/blank? (speech-region))
    (throw (ex-info "AZURE_SPEECH_REGION is not set." {}))))

(defn status-message
  "Describes an Azure Speech error status. Azure sends no error details in the body."
  [status _parsed-body]
  (str "Azure Speech returned status " status "."
       (case status
         400 " The narration request or voice was rejected."
         401 " Check that AZURE_SPEECH_KEY is valid for AZURE_SPEECH_REGION."
         429 " Wait a minute, or check your Azure Speech quota."
         (502 503) " Azure is having a problem. Try again later."
         "")))
