(ns prf.notebooks.qualification-test
  (:require [clojure.test :refer [deftest is]]
            [clojure.java.shell :as shell]
            [clojure.string :as str]
            [prf.notebooks.qualification :as qualification]
            [prf.notebooks.runner :as runner])
  (:import [java.nio.file Files Path]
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

(deftest clerk-edn-render-hash-ignores-only-process-local-object-identities
  (let [root (temp-dir)
        first-output (.resolve root "first.edn")
        second-output (.resolve root "second.edn")
        first-content "{:value #object[fixture.fn 0x123abc \\\"fixture.fn@123abc\\\"] :total 5}"
        second-content "{:value #object[fixture.fn 0x987def \\\"fixture.fn@987def\\\"] :total 5}"]
    (spit (.toFile first-output) first-content)
    (spit (.toFile second-output) second-content)
    (is (= (qualification/rendered-file-sha256 first-output)
           (qualification/rendered-file-sha256 second-output)))
    (spit (.toFile second-output)
          "{:value #object[fixture.fn 0x987def \\\"fixture.fn@987def\\\"] :total 6}")
    (is (not= (qualification/rendered-file-sha256 first-output)
              (qualification/rendered-file-sha256 second-output)))))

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
    (let [fixture-blobs {"data/fixtures/example.edn" "fixture-blob"}
          context {:source-path source :source-label "fixture.clj"
                   :output-root output :expected-pins {:prf-host "host-sha"}
                   :fixture-applicable? true
                   :expected-fixtures fixture-blobs :current-fixtures fixture-blobs
                   :dirty-host []
                   :dirty-projection []
                   :dirty-fixtures []
                   :expected-host-revision "host-sha" :current-host-revision "host-sha"}
          artifact {:notebook/id :yield-shortfall-partial-withdrawal-fills
                    :source/file-sha256 (runner/sha256-file source)
                    :prf-host/revision "host-sha"
                    :fixture/identities fixture-blobs
                    :dependency/source-pins {:prf-host "host-sha"}
                    :evaluation/output {:sha256 {"index.html" (runner/sha256-file html)
                                                 "index.edn" (qualification/rendered-file-sha256 edn-file)}
                                        :expected-markers ["Illustrative sequential model; not an observed protocol settlement"]}}
          checks (qualification/recompute-artifact-checks artifact context)]
      (is (every? #(contains? #{:pass :not-applicable} (:status %)) (vals checks)))
      (spit (.toFile html) "tampered")
      (let [tampered-checks (qualification/recompute-artifact-checks
                             artifact context)
            decision (qualification/export-decision
                      {:artifact artifact
                       :context context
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

(deftest missing-or-substituted-host-fixtures-deny-illustrative-export
  (let [fixtures {"data/fixtures/golden" "trusted-git-blob"}
        base-context {:source-path "/missing/source.clj"
                      :output-root "/missing/render"
                      :expected-pins {:prf-host "host-revision"}
                      :fixture-applicable? true
                      :expected-fixtures fixtures
                      :current-fixtures fixtures
                      :dirty-host []
                      :dirty-projection []
                      :dirty-fixtures []
                      :expected-host-revision "host-revision"
                      :current-host-revision "host-revision"}
        base-artifact {:notebook/id :yield-demo
                       :dependency/source-pins {:prf-host "host-revision"}
                       :prf-host/revision "host-revision"}
        export-args {:scope :illustrative
                     :classification "synthetic teaching model"
                     :claim-bound "No observed settlement."}
        missing (qualification/export-decision
                 (merge export-args {:artifact base-artifact :context base-context}))
        substituted (qualification/export-decision
                     (merge export-args
                            {:artifact (assoc base-artifact :fixture/identities
                                              {"data/fixtures/golden" "substituted-git-blob"})
                             :context base-context}))
        changed-worktree (qualification/export-decision
                          (merge export-args
                                 {:artifact (assoc base-artifact :fixture/identities fixtures)
                                  :context (assoc base-context :current-fixtures
                                                  {"data/fixtures/golden" "changed-working-tree-blob"})}))
        missing-host (qualification/export-decision
                      (merge export-args
                             {:artifact (assoc base-artifact :fixture/identities fixtures)
                              :context (assoc base-context :current-host-revision nil)}))
        dirty-implementation (qualification/export-decision
                              (merge export-args
                                     {:artifact (assoc base-artifact :fixture/identities fixtures)
                                      :context (assoc base-context :dirty-host
                                                      [" M src/resolver_sim/host_impl.clj"])}))]
    (is (false? (:allowed? missing)))
    (is (= :fixture-identities-unverified (:reason missing)))
    (is (false? (:allowed? substituted)))
    (is (= :fail (get-in substituted
                         [:projection :evidence/checks :fixture-identities :status])))
    (is (false? (:allowed? changed-worktree)))
    (is (= :fail (get-in changed-worktree
                         [:projection :evidence/checks :fixture-identities :status])))
    (is (false? (:allowed? missing-host)))
    (is (= :prf-host-revision-unverified (:reason missing-host)))
    (is (false? (:allowed? dirty-implementation)))
    (is (= :fail (get-in dirty-implementation
                         [:projection :evidence/checks :prf-host-working-tree :status])))
    (let [ignored-source (qualification/export-decision
                          (merge export-args
                                 {:artifact (assoc base-artifact :fixture/identities fixtures)
                                  :context (assoc base-context :dirty-projection
                                                  ["!! src/resolver_sim/ignored_source.clj"])}))]
      (is (false? (:allowed? ignored-source)))
      (is (= :fail (get-in ignored-source
                           [:projection :evidence/checks :prf-host-source-projection :status]))))))

(defn- git! [^Path root & args]
  (let [{:keys [exit out err]} (apply shell/sh (concat ["git"] args [:dir (str root)]))]
    (when-not (zero? exit)
      (throw (ex-info "Fixture test Git command failed" {:args args :err err})))
    (str/trim out)))

(deftest fixture-git-state-supports-directory-trees-and-detects-dirty-paths
  (let [root (temp-dir)
        tracked-file (.resolve root "data/notebooks.edn")
        fixture-file (.resolve root "data/fixtures/golden/fixture.edn")
        implementation-file (.resolve root "src/resolver_sim/host_impl.clj")
        ignored-source-file (.resolve root "src/resolver_sim/ignored_source.clj")
        gitignore (.resolve root ".gitignore")]
    (Files/createDirectories (.getParent tracked-file) (make-array FileAttribute 0))
    (Files/createDirectories (.getParent fixture-file) (make-array FileAttribute 0))
    (Files/createDirectories (.getParent implementation-file) (make-array FileAttribute 0))
    (spit (.toFile gitignore) "src/resolver_sim/ignored_source.clj\n")
    (spit (.toFile tracked-file) "{}\n")
    (spit (.toFile fixture-file) "{:fixture 1}\n")
    (spit (.toFile implementation-file) "(ns resolver-sim.host-impl)\n")
    (git! root "init")
    (git! root "config" "user.email" "fixture@example.invalid")
    (git! root "config" "user.name" "Fixture Test")
    (git! root "add" ".gitignore" "data/notebooks.edn" "data/fixtures/golden" "src/resolver_sim/host_impl.clj")
    (git! root "commit" "-m" "fixture baseline")
    (let [paths ["data/notebooks.edn" "data/fixtures/golden"]
          clean-state (runner/fixture-git-state root paths ["src"])]
      (is (= #{} (set (:dirty-fixtures clean-state))))
      (is (= [] (:dirty-host clean-state)))
      (is (= 2 (count (:fixtures clean-state))))
      (is (string? (get-in clean-state [:fixtures "data/fixtures/golden"])))
      (spit (.toFile implementation-file) "(ns resolver-sim.host-impl)\n(def changed true)\n")
      (let [dirty-host-state (runner/fixture-git-state root paths ["src"])]
        (is (some #(str/includes? % "src/resolver_sim/host_impl.clj")
                  (:dirty-host dirty-host-state)))
        (is (contains? (set (:dirty-projection dirty-host-state)) "src"))
        (is (= [] (:dirty-fixtures dirty-host-state))))
      (spit (.toFile implementation-file) "(ns resolver-sim.host-impl)\n")
      (spit (.toFile ignored-source-file) "(ns resolver-sim.ignored-source)\n")
      (let [ignored-state (runner/fixture-git-state root paths ["src"])]
        (is (= [] (:dirty-host ignored-state)))
        ;; Git's --ignored=matching reports the enclosing projected directory
        ;; when it contains the ignored source file.
        (is (contains? (set (:dirty-projection ignored-state)) "src"))
        (is (= [] (:dirty-fixtures ignored-state))))
      (Files/delete ignored-source-file)
      (spit (.toFile fixture-file) "{:fixture 2}\n")
      (let [dirty-state (runner/fixture-git-state root paths ["src"])]
        (is (contains? (set (:dirty-fixtures dirty-state)) "data/fixtures/golden"))
        (is (= (:fixtures clean-state) (:fixtures dirty-state)))))))
