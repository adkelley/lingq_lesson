(ns lingq-lesson.openai-test
  (:require
   [clojure.string :as string]
   [clojure.test :refer [deftest is]]
   [hato.client :as http]
   [lingq-lesson.api :as api]
   [lingq-lesson.openai.description :as desc]
   [lingq-lesson.openai :as openai]))

(deftest redact-headers-normalizes-and-redacts-authorization
  (is (= {"authorization" "[REDACTED]"
          "content-type" "application/json"}
         (api/redact-headers {"Authorization" "Bearer secret"
                              :content-type "application/json"})))
  (is (= {"ocp-apim-subscription-key" "[REDACTED]"}
         (api/redact-headers {"Ocp-Apim-Subscription-Key" "secret"}))))

(deftest throw-response-error-includes-openai-error-message
  (try
    (api/throw-response-error
     {:status 400
      :headers {}
      :body "{\"error\":{\"message\":\"Invalid request\"}}"}
     {"authorization" "Bearer secret"}
     openai/status-message)
    (is false "Expected OpenAI response error")
    (catch clojure.lang.ExceptionInfo e
      (is (string/includes? (.getMessage e)
                            "OpenAI returned status 400. Invalid request")))))

(deftest throw-response-error-redacts-request-authorization
  (try
    (api/throw-response-error
     {:status 401
      :headers {}
      :body "{\"error\":{\"message\":\"Bad key\"}}"}
     {"authorization" "Bearer secret"} openai/status-message)
    (is false "Expected OpenAI response error")
    (catch clojure.lang.ExceptionInfo e
      (is (= "[REDACTED]"
             (get-in (ex-data e) [:response :opts :headers "authorization"])))
      (is (= "Bad key"
             (get-in (ex-data e) [:body :error :message]))))))

(deftest body->string-decodes-byte-arrays
  (is (= "{\"error\":{\"message\":\"Invalid request\"}}"
         (api/body->string
          (.getBytes "{\"error\":{\"message\":\"Invalid request\"}}" "UTF-8")))))

(deftest generated-description-enforces-the-character-limit
  (let [limit (str (apply str (repeat 199 "湖")) "🌸")
        reply (atom (str limit "。"))]
    (with-redefs [openai/api-key (constantly "test")
                  http/post (fn [url opts]
                              (is (= openai/responses-url url))
                              (is (= "本文" (:input (api/decode (:body opts)))))
                              {:status 200
                               :body (api/encode {:output [{:type "message"
                                                            :content [{:type "output_text" :text @reply}]}]})})]
      (is (desc/valid-description? limit))
      (is (not (desc/valid-description? @reply)))
      (is (= limit (desc/generate! "本文")))
      (reset! reply " ")
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"empty lesson description"
                            (desc/generate! "本文"))))))
