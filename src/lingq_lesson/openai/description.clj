(ns lingq-lesson.openai.description
  (:require [clojure.string :as str]
            [hato.client :as http]
            [lingq-lesson.api :as api]
            [lingq-lesson.openai :as openai]))

(def ^:private character-limit 200)

(defn valid-description? [text]
  (and (string? text)
       (not (str/blank? text))
       (<= (.codePointCount ^String text 0 (count text)) character-limit)))

(defn generate! [text]
  (openai/require-api-key)
  (let [headers (api/request-headers (openai/api-key) "application/json")
        response (http/post openai/responses-url
                            {:headers headers
                             :throw-exceptions false
                             :body (api/encode
                                    {:model "gpt-4.1-mini"
                                     :instructions (str "Describe the supplied article for a Japanese lesson. "
                                                        "Write one concise, factual sentence in Japanese, at most "
                                                        character-limit " characters. Return only the description.")
                                     :input text})})]
    (when-not (<= 200 (:status response) 299)
      (api/throw-response-error response headers openai/status-message))
    (let [description (->> (:output (api/decode (:body response)))
                           (filter #(= "message" (:type %)))
                           (mapcat :content)
                           (filter #(= "output_text" (:type %)))
                           (map :text)
                           str/join
                           str/trim)]
      (when (str/blank? description)
        (throw (ex-info "OpenAI returned an empty lesson description." {})))
      (if (valid-description? description)
        description
        (subs description 0 (.offsetByCodePoints ^String description 0 character-limit))))))

(defn resolve-description! [candidate text dry-run?]
  (if (valid-description? candidate)
    candidate
    (when-not dry-run?
      (generate! text))))
