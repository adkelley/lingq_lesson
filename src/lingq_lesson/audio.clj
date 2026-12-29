(ns lingq-lesson.audio
  (:require
   [babashka.fs :as fs]
   [babashka.process :refer [shell]]))

(def ^:private sample-rate 24000)

(def ^:private pause-bytes
  "Length of 0.4 seconds of silence in 16-bit mono PCM."
  (long (* sample-rate 2 0.4)))

(defn require-ffmpeg!
  "Throws unless ffmpeg is on the PATH."
  []
  (when-not (fs/which "ffmpeg")
    (throw (ex-info "ffmpeg not found. Install it to create lesson audio." {}))))

(defn join-pcm
  "Joins PCM byte arrays in order, separated by a short silence."
  [segments]
  (let [out (java.io.ByteArrayOutputStream.)]
    (doseq [segment (interpose (byte-array pause-bytes) segments)]
      (.writeBytes out segment))
    (.toByteArray out)))

(defn pcm->mp3!
  "Encodes 24 kHz 16-bit mono PCM bytes as MP3 bytes with ffmpeg."
  [pcm]
  (let [{:keys [exit out err]}
        (shell {:in pcm :out :bytes :err :string :continue true}
               "ffmpeg" "-v" "error"
               "-f" "s16le" "-ar" (str sample-rate) "-ac" "1" "-i" "pipe:0"
               "-c:a" "libmp3lame" "-b:a" "64k" "-f" "mp3" "pipe:1")]
    (when-not (zero? exit)
      (throw (ex-info "Could not encode lesson audio as MP3." {:exit exit :err err})))
    out))
