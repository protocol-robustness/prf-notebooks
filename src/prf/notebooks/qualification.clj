(ns prf.notebooks.qualification
  "Read-only freshness check for retained notebook qualification records.

  A record proves that a notebook source was executed successfully. It says
  nothing about the current source once that source changes, so this namespace
  recomputes the digests each record binds and reports what has drifted. It
  never executes a notebook and never writes a record.

  Usage: bb -cp src -m prf.notebooks.qualification [status|verify] [--json-free]"
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.security MessageDigest]))

(defn- repo-root []
  (io/file (or (System/getenv "PRF_NOTEBOOKS_REPO") ".")))

(defn- read-edn [file]
  (edn/read-string (slurp file)))

(defn- sha256-hex [^java.io.File file]
  (let [digest (MessageDigest/getInstance "SHA-256")]
    (.update digest (java.nio.file.Files/readAllBytes (.toPath file)))
    (apply str (map #(format "%02x" (bit-and % 0xff)) (.digest digest)))))

(defn- bound-files
  "Record key -> file whose digest the record binds."
  [root]
  {:source/registry-sha256 (io/file root "data/notebooks.edn")
   :source/runtime-lock-sha256 (io/file root "data/notebook-runtime.edn")
   :source/runner-sha256 (io/file root "src/prf/notebooks/runner.clj")})

(defn classify
  "Classify one registry entry against its retained record.

  Statuses:
    :missing          no record retained
    :failed           record reports a non-passed evaluation
    :legacy           record has no notebook source digest
    :source-changed   notebook source differs from the evaluated source
    :bindings-changed source matches; registry, runtime lock or runner differ
    :current          every bound digest matches"
  [root {:keys [id path]}]
  (let [record-file (io/file root "qualifications" (str (name id) ".edn"))
        source-file (io/file root path)]
    (cond
      (not (.exists record-file))
      {:id id :status :missing}

      (not (.exists source-file))
      {:id id :status :source-missing :path path}

      :else
      (let [record (read-edn record-file)
            current (sha256-hex source-file)
            recorded (:source/notebook-sha256 record)
            drifted (into []
                          (keep (fn [[k file]]
                                  (when (not= (get record k) (sha256-hex file)) k)))
                          (bound-files root))]
        (cond
          (not= :passed (:evaluation/status record))
          {:id id :status :failed}

          (nil? recorded)
          {:id id :status :legacy}

          (not= recorded current)
          {:id id :status :source-changed
           :recorded (subs recorded 0 12) :current (subs current 0 12)}

          (seq drifted)
          {:id id :status :bindings-changed :drifted drifted}

          :else
          {:id id :status :current})))))

(defn survey
  "Classify every non-archived registry notebook."
  [root]
  (let [registry (read-edn (io/file root "data/notebooks.edn"))]
    (->> (:notebooks registry)
         (remove #(= :archived (:status %)))
         (mapv (fn [entry]
                 (assoc (classify root entry)
                        :registry-status (:status entry)))))))

(defn- print-report! [results]
  (let [by-status (group-by :status results)]
    (println "Qualification freshness")
    (doseq [[status rows] (sort-by (comp str key) by-status)]
      (println (format "  %-18s %d" (name status) (count rows))))
    (doseq [status [:source-changed :bindings-changed :legacy :missing :failed :source-missing]
            :let [rows (get by-status status)]
            :when (seq rows)]
      (println)
      (println (str (name status) ":"))
      (doseq [{:keys [id registry-status]} (sort-by :id rows)]
        (println (str "  " (name id) "  [" (some-> registry-status name) "]"))))
    (let [verified-stale (filter #(and (= :verified (:registry-status %))
                                       (not= :current (:status %)))
                                 results)]
      (println)
      (println (str "Labelled :verified but not current: " (count verified-stale)
                    " of " (count (filter #(= :verified (:registry-status %)) results)))))))

(defn -main [& args]
  (let [command (or (first args) "status")
        results (survey (repo-root))]
    (print-report! results)
    (when (and (= command "verify")
               (some #(not (contains? #{:current :bindings-changed} (:status %))) results))
      (System/exit 1))
    (when (not (contains? #{"status" "verify"} command))
      (println "Usage: status | verify")
      (System/exit 2))))
