(ns prf.notebooks.qualification-test
  (:require [clojure.test :refer [deftest is]]
            [prf.notebooks.qualification :as qualification]
            [prf.notebooks.runner :as runner])
  (:import [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(defn- temp-dir []
  (Files/createTempDirectory "prf-qualification-test-" (make-array FileAttribute 0)))

(defn- passing-projection []
  {:dimensions
   (into {}
         (map (fn [dimension]
                [dimension {:status :pass
                            :reason "forged test input"
                            :bound "test only"
                            :evidence ["fake.edn"]}]))
         qualification/dimensions)})

(deftest forged-stored-qualification-cannot-authorize-qualified-export
  (let [artifact {:notebook/id :yield-demo
                  :evaluation/status :passed
                  :qualification/status :qualified
                  :qualification/projection (passing-projection)}
        decision (qualification/export-decision
                  {:artifact artifact
                   :context {:source-path "/path/that/does/not/exist.clj"
                             :output-root "/path/that/does/not/exist"
                             :expected-pins {:prf-host "abc"}}
                   :scope :qualified
                   :claim-bound "Synthetic display only; no verified settlement."})]
    (is (false? (:allowed? decision)))
    (is (= :not-qualified (:status decision)))
    (is (= :not-run (get-in decision
                            [:projection :dimensions :economic-reconciliation :status])))
    (is (contains? #{:blocked :fail}
                   (get-in decision
                           [:projection :dimensions
                            :structural-integrity-binding-semantic-verification :status])))))

(deftest all-pass-dimensions-require-evidence-references
  (let [projection (assoc-in (passing-projection)
                             [:dimensions :economic-reconciliation :evidence] [])]
    (is (seq (qualification/qualification-shape-errors projection)))
    (is (= :invalid-dimension-record
           (:error (last (qualification/qualification-shape-errors projection)))))))

(deftest illustrative-export-requires-explicit-bounds
  (let [artifact {:notebook/id :yield-demo :dependency/source-pins {}}
        context {:source-path "/missing/source.clj"
                 :output-root "/missing/output"
                 :expected-pins {}}
        missing-bound (qualification/export-decision
                       {:artifact artifact :context context :scope :illustrative})
        bounded (qualification/export-decision
                 {:artifact artifact :context context :scope :illustrative
                  :classification "synthetic sequential teaching model"
                  :claim-bound "No protocol settlement or transfer evidence."})]
    (is (false? (:allowed? missing-bound)))
    (is (true? (:allowed? bounded)))
    (is (= :illustrative-not-qualified (:status bounded)))
    (is (= :not-run (get-in bounded
                            [:projection :dimensions :source-authentication :status])))))

(deftest export-command-requires-an-exact-output-root
  (is (= {:error :output-root-required}
         (runner/export-options ["--scope" "illustrative"])))
  (is (= {:error :claim-bound-required}
         (runner/export-options ["--scope" "qualified"
                                 "--output-root" ".cache/notebooks/yield-demo"])))
  (is (= {:scope :qualified :output-root ".cache/notebooks/yield-demo"
          :claim-bound "not production" :classification "candidate"}
         (runner/export-options ["--scope" "qualified"
                                 "--output-root" ".cache/notebooks/yield-demo"
                                 "--claim-bound" "not production"
                                 "--classification" "candidate"]))))

(deftest recomputed-identity-checks-accept-exact-current-bytes
  (let [root (temp-dir)
        source (.resolve root "notebook.clj")
        output (.resolve root "out")
        html (.resolve output "index.html")
        edn-file (.resolve output "index.edn")]
    (Files/createDirectories output (make-array FileAttribute 0))
    (spit (.toFile source) "(ns fixture)\n")
    (spit (.toFile html) "<p>Illustrative sequential model; not an observed protocol settlement</p>")
    (spit (.toFile edn-file) "{:rendered true}")
    (let [artifact {:notebook/id :yield-shortfall-partial-withdrawal-fills
                    :source/file-sha256 (runner/sha256-file source)
                    :dependency/source-pins {:prf-host "host-sha"}
                    :evaluation/output {:sha256 {"index.html" (runner/sha256-file html)
                                                 "index.edn" (runner/sha256-file edn-file)}
                                        :expected-markers ["Illustrative sequential model; not an observed protocol settlement"]}}
          checks (qualification/recompute-artifact-checks
                  artifact {:source-path source :source-label "fixture.clj"
                            :output-root output :expected-pins {:prf-host "host-sha"}})]
      (is (every? #(= :pass (:status %)) (vals checks)))
      (spit (.toFile html) "tampered")
      (let [tampered-checks (qualification/recompute-artifact-checks
                             artifact {:source-path source :source-label "fixture.clj"
                                       :output-root output
                                       :expected-pins {:prf-host "host-sha"}})
            decision (qualification/export-decision
                      {:artifact artifact
                       :context {:source-path source :source-label "fixture.clj"
                                 :output-root output
                                 :expected-pins {:prf-host "host-sha"}}
                       :scope :illustrative
                       :classification "bounded fixture"
                       :claim-bound "Rendered example only."})]
        (is (= :fail (:status (:rendered-integrity tampered-checks))))
        (is (false? (:allowed? decision)))
        (is (= :artifact-integrity-failed (:reason decision)))))))

(deftest artifact-paths-cannot-traverse-or-follow-symlinks
  (let [root (temp-dir)
        outside (.resolve (temp-dir) "outside.html")]
    (spit (.toFile outside) "outside")
    (let [traversal (try
                      (qualification/recompute-artifact-checks
                       {:evaluation/output {:sha256 {"../outside.html" "bad"}}}
                       {:source-path (.resolve root "source.clj")
                        :output-root (.resolve root "out") :expected-pins {}})
                      nil
                      (catch clojure.lang.ExceptionInfo _ :rejected))]
      (is (= :rejected traversal)))
    (let [link (.resolve root "linked.html")]
      (try
        (Files/createSymbolicLink link outside (make-array FileAttribute 0))
        (let [symlink (try
                        (qualification/recompute-artifact-checks
                         {:evaluation/output {:sha256 {"linked.html" "bad"}}}
                         {:source-path (.resolve root "source.clj")
                          :output-root root :expected-pins {}})
                        nil
                        (catch clojure.lang.ExceptionInfo _ :rejected))]
          (is (= :rejected symlink)))
        (catch UnsupportedOperationException _
          (is true "symbolic links are unavailable on this platform"))))))
