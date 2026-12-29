(ns lingq-lesson.typesafe-test
  (:require
   [cheshire.core :as json]
   [clojure.test :refer [deftest is testing]]
   [hato.client :as hc]
   [lingq-lesson.typesafe :as typesafe]))

(defn- ask!
  "Runs questions with a mocked HTTP client."
  [respond]
  (with-redefs [typesafe/api-key "test-key"
                hc/post respond]
    (typesafe/questions {:state "本文" :questions {:category {:type "choice"}}})))

(deftest questions-posts-to-the-pinned-model
  (let [request (atom nil)]
    (is (= {:answers {:category {:choice "culture"}}}
           (ask! (fn [url opts]
                   (reset! request {:url url :body (json/decode (:body opts) keyword)})
                   {:status 200 :headers {} :body "{\"answers\":{\"category\":{\"choice\":\"culture\"}}}"}))))
    (is (= {:url typesafe/url
            :body {:model "jev-1.16.0"
                   :state "本文"
                   :questions {:category {:type "choice"}}}}
           @request))))

(deftest questions-reports-error-statuses-without-the-key
  (doseq [[status body message]
          [[401 "" "TypeSafe returned status 401. Check that TYPESAFE_API_KEY is set and valid."]
           [400 "{\"detail\":{\"message\":\"Unknown model\"}}" "TypeSafe returned status 400. Unknown model"]
           [422 "{\"detail\":[{\"msg\":\"Field required\"}]}" "TypeSafe returned status 422. The request body failed validation."]]]
    (testing (str "status " status)
      (let [error (try
                    (ask! (constantly {:status status :headers {} :body body}))
                    (catch clojure.lang.ExceptionInfo e e))]
        (is (= message (ex-message error)))
        (is (= "[REDACTED]"
               (get-in (ex-data error) [:response :opts :headers "authorization"])))))))
