(ns notebooks.serve
  (:require [nextjournal.clerk :as clerk]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [resolver-sim.config.hardening :as hardening]
            [resolver-sim.logging :as log])
  (:import [java.nio.file Files LinkOption Path Paths]
           [java.nio.file.attribute FileAttribute]))

(defn- notebook-root []
  (if-let [resource (io/resource "notebooks/index.clj")]
    (.getParent (Paths/get (.toURI resource)))
    (throw (ex-info "Cannot locate extracted notebook sources on the classpath" {}))))

(defn- install-notebook-route! [^Path root]
  (let [cwd (.toAbsolutePath (Paths/get "." (make-array String 0)))
        route-root (.resolve cwd "notebooks")
        target (.toRealPath root (make-array LinkOption 0))]
    (if (Files/exists route-root (into-array LinkOption [LinkOption/NOFOLLOW_LINKS]))
      (if (= target (.toRealPath route-root (make-array LinkOption 0)))
        false
        (throw (ex-info "Cannot expose extracted notebooks at ./notebooks: path already exists"
                        {:path (str route-root) :source (str target)})))
      (do
        (Files/createSymbolicLink route-root target (make-array FileAttribute 0))
        (log/info! "notebook/source-route-installed"
                   {:path (str route-root) :source (str target) :cleanup :jvm-shutdown})
        (.addShutdownHook
         (Runtime/getRuntime)
         (Thread. ^Runnable (fn [] (Files/deleteIfExists route-root))
                  "prf-notebooks-route-cleanup"))
        true))))

(defn- read-edn-file [^Path root relative]
  ;; The extracted notebook root is <repo>/notebooks; data files sit beside it.
  (let [file (.toFile (.resolve (.getParent root) relative))]
    (when (.exists file)
      (edn/read-string (slurp file)))))

(def ^:private first-route-ids
  "Mirrors the ordered newcomer route on the hub (notebooks/index.clj)."
  [:read-only-reachability
   :pro-rata-programme-progression
   :withdrawal-policy-comparison
   :independently-examine-allocation])

(defn- preload-plan
  "Registry-driven list of notebooks to evaluate at startup.

  Featured experiences and the newcomer route must initialise; other
  notebooks are best-effort. External-application notebooks are never
  evaluated here: they need their own execution profile."
  [^Path root]
  (let [registry (read-edn-file root "data/notebooks.edn")
        runtime (read-edn-file root "data/notebook-runtime.edn")
        classes (:notebooks runtime)
        entries (:notebooks registry)
        by-id (into {} (map (juxt :id identity)) entries)
        required (distinct
                  (concat first-route-ids
                          (map :id (filter #(get-in % [:presentation :featured?]) entries))))
        eligible? (fn [id]
                    (let [entry (get by-id id)]
                      (and entry
                           (not= :external-application (get classes id))
                           (not (contains? #{:failed :requires-review :stale :archived}
                                           (:status entry))))))]
    {:required (filterv eligible? required)
     :skipped-external (filterv #(= :external-application (get classes %)) required)
     :paths (into {} (map (juxt :id #(subs (:path %) (count "notebooks/")))) entries)}))

(defn- show-notebook!
  "Evaluate one notebook. Returns :ok, :missing or the failure message."
  [^Path root filename]
  (let [path (.resolve root filename)
        route-path (str (.resolve (Paths/get "notebooks" (make-array String 0)) filename))]
    (if (.exists (.toFile path))
      (try
        (clerk/show! route-path)
        :ok
        (catch Exception error
          (log/warn! "notebook/server-evaluation-failed"
                     {:path route-path :error (.getMessage error)})
          (or (.getMessage error) (str (class error)))))
      (do (log/warn! "notebook/server-skipping-missing" {:path (str path)})
          :missing))))

(defn -main [& args]
  (let [smoke? (some #{"--smoke"} args)
        port (hardening/value :notebook-port {:fallback 7777})
        nrepl-port (hardening/value :notebook-api-port {:fallback 7778})
        root (notebook-root)]
    (install-notebook-route! root)
    (log/info! "notebook/server-starting" {:port port})
    (println (str "Starting Clerk notebook server on http://localhost:" port "/notebooks/index.clj"))
    (clerk/serve! {:watch-paths ["src" "data" "protocols_src" "notebooks"]
                   :browse false
                   :port port
                   :render-nrepl {:port nrepl-port}})
    ;; Pre-evaluate the featured experiences so they are reachable by URL
    ;; without a file-change trigger, and report any that fail to initialise.
    (let [{:keys [required skipped-external paths]} (preload-plan root)
          results (into {} (map (fn [id] [id (show-notebook! root (get paths id))])) required)
          failures (into {} (remove (comp #{:ok} val)) results)]
      (when (seq skipped-external)
        (println "Not evaluated here (external-application profile):"
                 (str/join ", " (map name skipped-external))))
      (if (seq failures)
        (do (println "FEATURED NOTEBOOKS FAILED TO INITIALISE:")
            (doseq [[id msg] failures]
              (println (str "  " (name id) ": " msg))))
        (println (str "All " (count results) " featured notebooks initialised.")))
      ;; Index is shown last: it becomes the default landing page.
      (show-notebook! root "index.clj")
      (when smoke?
        (System/exit (if (seq failures) 1 0))))))
