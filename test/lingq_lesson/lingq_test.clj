(ns lingq-lesson.lingq-test
  (:require
   [clojure.test :refer [deftest is]]
   [hato.client :as hc]
   [lingq-lesson.lingq :as lingq]))

(defn- part-content [multipart name]
  (:content (first (filter #(= name (:name %)) multipart))))

(deftest patch-course-sends-fields-and-parses-response
  (let [fields {:title "新しいコース名"}
        calls (atom [])]
    (with-redefs-fn {#'lingq/request-headers
                     (constantly {"authorization" "Token test-key"})
                     #'hc/patch
                     (fn [url opts]
                       (swap! calls conj [url opts])
                       {:status 200 :body "{\"id\":2948600,\"title\":\"新しいコース名\"}"})}
      (fn []
        (is (= {:id 2948600 :title "新しいコース名"}
               (lingq/patch-course 2948600 fields)))
        (is (= [["https://www.lingq.com/api/v3/ja/collections/2948600/"
                 {:headers {"authorization" "Token test-key"}
                  :form-params fields
                  :throw-exceptions false}]]
               @calls))))))

(deftest patch-course-reports-api-errors-with-redacted-authorization
  (with-redefs-fn {#'lingq/request-headers
                   (constantly {"authorization" "Token test-key"})
                   #'hc/patch
                   (fn [_ _]
                     {:status 403 :headers {} :body "{\"detail\":\"Forbidden\"}"})}
    (fn []
      (try
        (lingq/patch-course 2948600 {:title "New title"})
        (is false "Expected LingQ response error")
        (catch clojure.lang.ExceptionInfo e
          (is (= 403 (:status (ex-data e))))
          (is (= {:detail "Forbidden"} (:body (ex-data e))))
          (is (= "[REDACTED]"
                 (get-in (ex-data e) [:response :opts :headers "authorization"]))))))))

(deftest patch-lesson-sends-fields-and-parses-response
  (let [fields {:collection 2948600 :title "New title"}
        calls (atom [])]
    (with-redefs-fn {#'lingq/request-headers
                     (constantly {"authorization" "Token test-key"})
                     #'hc/patch
                     (fn [url opts]
                       (swap! calls conj [url opts])
                       {:status 200 :body "{\"id\":46657394,\"title\":\"New title\"}"})}
      (fn []
        (is (= {:id 46657394 :title "New title"}
               (lingq/patch-lesson 46657394 fields)))
        (is (= [["https://www.lingq.com/api/v3/ja/lessons/46657394/"
                 {:headers {"authorization" "Token test-key"}
                  :form-params fields
                  :throw-exceptions false}]]
               @calls))))))

(deftest patch-lesson-reports-api-errors-with-redacted-authorization
  (with-redefs-fn {#'lingq/request-headers
                   (constantly {"authorization" "Token test-key"})
                   #'hc/patch
                   (fn [_ _]
                     {:status 403 :headers {} :body "{\"detail\":\"Forbidden\"}"})}
    (fn []
      (try
        (lingq/patch-lesson 46657394 {:title "New title"})
        (is false "Expected LingQ response error")
        (catch clojure.lang.ExceptionInfo e
          (is (= 403 (:status (ex-data e))))
          (is (= {:detail "Forbidden"} (:body (ex-data e))))
          (is (= "[REDACTED]"
                 (get-in (ex-data e) [:response :opts :headers "authorization"]))))))))

(deftest multipart-parts-includes-original-url
  (let [multipart (#'lingq/multipart-parts {:title "Title"
                                            :text "Text"
                                            :status "private"
                                            :level 3
                                            :tags ["news"]
                                            :description "Description"
                                            :original-url "https://example.com/article"})]
    (is (= "https://example.com/article"
           (part-content multipart "originalUrl")))))

(deftest get-my-collections-fetches-and-parses-collections
  (let [request (atom nil)
        response-body "[{\"id\":123456,\"title\":\"Japanese Politics\"}]"]
    (with-redefs-fn {#'lingq/request-headers (constantly {"authorization" "Token test-key"})
                     #'hc/get (fn [url opts]
                                (reset! request {:url url :opts opts})
                                {:status 200
                                 :headers {}
                                 :body response-body})}
      (fn []
        (is (= [{:id 123456 :title "Japanese Politics"}]
               (lingq/get-my-collections "ja")))
        (is (= "https://www.lingq.com/api/v3/ja/collections/my/"
               (:url @request)))
        (is (= {"authorization" "Token test-key"}
               (get-in @request [:opts :headers])))
        (is (= false (get-in @request [:opts :throw-exceptions])))))))

(deftest get-my-collections-throws-on-api-error
  (with-redefs-fn {#'lingq/request-headers (constantly {"authorization" "Token test-key"})
                   #'hc/get (fn [_ _]
                              {:status 401
                               :headers {}
                               :body "{\"detail\":\"Invalid token.\"}"})}
    (fn []
      (try
        (lingq/get-my-collections "ja")
        (is false "Expected LingQ response error")
        (catch clojure.lang.ExceptionInfo e
          (is (= 401 (get-in (ex-data e) [:status])))
          (is (= {:detail "Invalid token."}
                 (get-in (ex-data e) [:body]))))))))

(deftest multipart-parts-includes-course-id
  (let [multipart (#'lingq/multipart-parts
                   {:title "Title"
                    :text "Text"
                    :status "private"
                    :level 3
                    :tags ["news"]
                    :description "Description"
                    :original-url "https://example.com/article"
                    :course-id 123456})]
    (is (= "123456"
           (part-content multipart "collection")))))

(deftest multipart-parts-omits-course-id-when-nil
  (let [multipart (#'lingq/multipart-parts
                   {:title "Title"
                    :text "Text"
                    :status "private"
                    :level 3
                    :tags ["news"]
                    :description "Description"
                    :original-url "https://example.com/article"
                    :course-id nil})]
    (is (nil? (part-content multipart "collection")))))

(deftest delete-course-sends-request-and-accepts-empty-responses
  (doseq [status [202 204]
          body [nil ""]]
    (let [calls (atom [])]
      (with-redefs-fn {#'lingq/lingq-api-key "test-key"
                       #'hc/delete (fn [url opts]
                                     (swap! calls conj [url opts])
                                     {:status status :body body})}
        (fn []
          (is (nil? (lingq/delete-collection 2942688)))
          (is (= [["https://www.lingq.com/api/v3/ja/collections/2942688/"
                   {:headers {"authorization" "Token test-key"}
                    :throw-exceptions false}]] @calls)))))))

(deftest missing-key-prevents-requests
  (doseq [key-value [nil "" "   "]]
    (with-redefs-fn {#'lingq/lingq-api-key key-value
                     #'hc/delete (fn [& _] (throw (AssertionError. "Unexpected deletion")))
                     #'hc/get (fn [& _] (throw (AssertionError. "Unexpected GET")))}
      (fn []
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"not set"
                              (lingq/delete-collection 2942688)))
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"not set"
                              (lingq/get-my-collections "ja")))))))

(deftest delete-course-reports-errors-with-redaction
  (doseq [[status body] [[401 ""] [403 "{\"detail\":\"Forbidden\"}"] [404 nil] [500 ""]]]
    (with-redefs-fn {#'lingq/lingq-api-key "test-key"
                     #'hc/delete (fn [& _] {:status status :headers {} :body body})}
      (fn []
        (try
          (lingq/delete-collection 2942688)
          (is false "Expected response error")
          (catch clojure.lang.ExceptionInfo e
            (is (= status (:status (ex-data e))))
            (is (= "[REDACTED]"
                   (get-in (ex-data e) [:response :opts :headers "authorization"])))
            (is (not (.contains (pr-str (ex-data e)) "test-key")))))))))

(deftest delete-lesson-sends-request-and-accepts-empty-responses
  (doseq [status [202 204]
          body [nil ""]]
    (let [calls (atom [])]
      (with-redefs-fn {#'lingq/lingq-api-key "test-key"
                       #'hc/delete (fn [url opts]
                                     (swap! calls conj [url opts])
                                     {:status status :body body})}
        (fn []
          (is (nil? (lingq/delete-lesson 46657394)))
          (is (= [["https://www.lingq.com/api/v3/ja/lessons/46657394/"
                   {:headers {"authorization" "Token test-key"}
                    :throw-exceptions false}]]
                 @calls)))))))

(deftest delete-lesson-reports-errors-with-redaction
  (doseq [[status body] [[401 ""] [403 "{\"detail\":\"Forbidden\"}"] [404 nil] [500 ""]]]
    (with-redefs-fn {#'lingq/lingq-api-key "test-key"
                     #'hc/delete (fn [& _] {:status status :headers {} :body body})}
      (fn []
        (try
          (lingq/delete-lesson 46657394)
          (is false "Expected response error")
          (catch clojure.lang.ExceptionInfo e
            (is (= status (:status (ex-data e))))
            (is (= "[REDACTED]"
                   (get-in (ex-data e) [:response :opts :headers "authorization"])))
            (is (not (.contains (pr-str (ex-data e)) "test-key")))))))))

(deftest multipart-labels-a-png-cover-as-png
  (let [png (.decode (java.util.Base64/getDecoder)
                     "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=")
        parts (#'lingq/multipart-parts {:text "本文" :image png})
        image-part (first (filter #(= "image" (:name %)) parts))]
    (is (= "image/png" (:content-type image-part)))
    (is (re-find #"(?i)\.png$" (:file-name image-part)))))

(deftest multipart-without-a-cover-contains-only-named-parts
  (let [parts (#'lingq/multipart-parts {:text "本文"})]
    (is (every? :name parts))
    (is (not-any? #(= "image" (:name %)) parts))))

(deftest multipart-omits-original-url-for-a-local-article
  (let [parts (#'lingq/multipart-parts {:title "湖の朝" :text "朝の散歩です。"
                                        :status "private" :level 3})]
    (is (not-any? #(= "originalUrl" (:name %)) parts))))

(deftest multipart-includes-description-only-when-supplied
  (let [lesson {:title "湖の朝" :text "朝の散歩です。" :status "private" :level 3}
        description "湖のほとりで見た朝の風景"]
    (is (not-any? #(= "description" (:name %)) (#'lingq/multipart-parts lesson)))
    (is (= description
           (part-content (#'lingq/multipart-parts (assoc lesson :description description))
                         "description")))))
