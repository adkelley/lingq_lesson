#!/usr/bin/env bb
;; Minimal nREPL client for the Zed "nREPL: eval selection" task.
;;
;; Evaluates ZED_SELECTED_TEXT in the namespace of ZED_FILE, using ONE persistent
;; nREPL session whose id is saved in .zed/.nrepl-session.
;;
;; Why not clj-nrepl-eval: it keys its session to its grandparent process, and
;; every Zed task run is a new shell, so each run would get a fresh session.
;; A persistent session keeps definitions and the current namespace between
;; evaluations, as in any editor REPL.

(require '[bencode.core :as b]
         '[clojure.java.io :as io]
         '[clojure.string :as str])
(import '[java.net Socket]
        '[java.io PushbackInputStream])

(def session-file ".zed/.nrepl-session")

(defn die [msg]
  (binding [*out* *err*] (println msg))
  (System/exit 1))

(defn decode [x]
  (cond (bytes? x)      (String. ^bytes x "UTF-8")
        (map? x)        (into {} (map (fn [[k v]] [(decode k) (decode v)])) x)
        (sequential? x) (mapv decode x)
        :else           x))

(defn file-ns
  "Namespace symbol from the file's leading (ns ...) form, or nil."
  [path]
  (when (and path (re-find #"\.clj[c]?$" path) (.exists (io/file path)))
    (try
      (with-open [r (java.io.PushbackReader. (io/reader path))]
        (let [form (read {:read-cond :allow :eof nil} r)]
          (when (and (seq? form) (= 'ns (first form)))
            (second form))))
      (catch Exception _ nil))))

(let [port (or (some-> (io/file ".nrepl-port") (#(when (.exists %) (slurp %))) str/trim parse-long)
               (die "No .nrepl-port here: start the REPL first (Zed task \"nREPL: start server\")."))
      code (System/getenv "ZED_SELECTED_TEXT")
      _    (when (str/blank? code) (die "Nothing selected."))
      ns-sym (file-ns (System/getenv "ZED_FILE"))]
  (with-open [sock (Socket. "127.0.0.1" (int port))]
    (let [out   (.getOutputStream sock)
          in    (PushbackInputStream. (.getInputStream sock))
          ids   (atom 0)
          send! (fn [m]
                  (let [id (str (swap! ids inc))]
                    (b/write-bencode out (assoc m "id" id))
                    (.flush out)
                    id))
          ;; Read replies for `id` until "done". Streams out/err as they
          ;; arrive; prints values only when print-values? is true.
          recv! (fn [id print-values?]
                  (loop [result {}]
                    (let [msg (decode (b/read-bencode in))]
                      (if (not= id (get msg "id"))
                        (recur result)
                        (do
                          (when-let [s (get msg "out")] (print s) (flush))
                          (when-let [s (get msg "err")]
                            (binding [*out* *err*] (print s) (flush)))
                          (when (and print-values? (contains? msg "value"))
                            (println "=>" (get msg "value")))
                          (let [result (merge result (select-keys msg ["new-session" "sessions" "ex"]))]
                            (if (some #{"done"} (get msg "status"))
                              result
                              (recur result))))))))
          live  (set (get (recv! (send! {"op" "ls-sessions"}) false) "sessions"))
          saved (let [f (io/file session-file)]
                  (when (.exists f) (str/trim (slurp f))))
          session (if (contains? live saved)
                    saved
                    (let [sid (get (recv! (send! {"op" "clone"}) false) "new-session")]
                      (spit session-file sid)
                      sid))]
      ;; Make sure the file's namespace is loaded (no reload) before using it.
      (when ns-sym
        (let [r (recv! (send! {"op" "eval" "session" session
                               "code" (format "(when-not (find-ns '%s) (require '%s))" ns-sym ns-sym)})
                       false)]
          (when (get r "ex") (System/exit 1))))
      (let [r (recv! (send! (cond-> {"op" "eval" "session" session "code" code}
                              ns-sym (assoc "ns" (str ns-sym))))
                     true)]
        (when (get r "ex") (System/exit 1))))))
