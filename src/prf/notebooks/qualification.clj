(ns prf.notebooks.qualification
  (:require [clojure.set :as set]
            [clojure.string :as str])
  (:import [java.nio.file Files Path Paths LinkOption]
           [java.security MessageDigest]))

(def dimensions
  [:model-classification
   :economic-reconciliation
   :deterministic-replay
   :independent-comparison
   :structural-integrity-binding-semantic-verification
   :source-authentication
   :contract-execution
   :researcher-ratification
   :operational-qualification
   :publication])

(def trusted-markers
  {:hardening-artifact ["HARDENING EVIDENCE"]
   :portable-canonical-package ["Portable canonical package example"]
   :report ["Evidence Control Panel" "s04-dispute-timeout-autocancel"]
   :canonical-framing ["Consecutive Concatenation, Made Visible"]
   :yield-shortfall-partial-withdrawal-fills
   ["Illustrative sequential model; not an observed protocol settlement"]})

(defn expected-markers [notebook-id]
  (get trusted-markers notebook-id []))

(def dimension-statuses
  #{:pass :fail :not-run :not-applicable :blocked :verified :invalid :unknown})

(defn- valid-na? [dimension]
  (and (= :not-applicable (:status dimension))
       (string? (:reason dimension)) (not (str/blank? (:reason dimension)))
       (string? (:bound dimension)) (not (str/blank? (:bound dimension)))))

(defn valid-dimension? [dimension]
  (and (map? dimension)
       (contains? dimension-statuses (:status dimension))
       (if (= :not-applicable (:status dimension))
         (valid-na? dimension)
         (and (string? (:reason dimension))
              (not (str/blank? (:reason dimension)))
              (string? (:bound dimension))
              (not (str/blank? (:bound dimension)))
              (vector? (:evidence dimension))
              (or (not= :pass (:status dimension))
                  (seq (:evidence dimension)))))))

(defn qualification-shape-errors [projection]
  (let [actual (set (keys (:dimensions projection)))
        required (set dimensions)]
    (cond-> []
      (not= actual required)
      (conj {:error :dimension-set-mismatch
             :missing (set/difference required actual)
             :unexpected (set/difference actual required)})
      (some (fn [[_ value]] (not (valid-dimension? value)))
            (:dimensions projection))
      (conj {:error :invalid-dimension-record}))))

(defn- qualified? [projection]
  (and (empty? (qualification-shape-errors projection))
       (every? (fn [[_ dimension]]
                 (or (= :pass (:status dimension))
                     (valid-na? dimension)))
               (:dimensions projection))))

(defn- sha256-file [^Path path]
  (let [digest (MessageDigest/getInstance "SHA-256")]
    (apply str (map #(format "%02x" (bit-and 0xff %))
                    (.digest digest (Files/readAllBytes path))))))

(defn normalize-rendered-edn
  "Remove JVM identity hashes from Clerk's EDN transport output.

  Clerk serializes function values as #object records containing the process
  identity hash twice. Those values do not affect the rendered notebook and
  change between identical builds. Keep the object class and all other EDN
  bytes bound while replacing only those process-local identities."
  [content]
  (str/replace content
               #"(?s)#object\[[^\]]*\]"
               (fn [object]
                 (-> object
                     (str/replace #"0x[0-9a-fA-F]+" "0x<process-local>")
                     (str/replace #"@[0-9a-fA-F]+" "@<process-local>")))))

(defn rendered-file-sha256 [^Path path]
  (let [edn-output? (str/ends-with? (str (.getFileName path)) ".edn")
        bytes (if edn-output?
                (.getBytes (normalize-rendered-edn (slurp (.toFile path)))
                           java.nio.charset.StandardCharsets/UTF_8)
                (Files/readAllBytes path))
        digest (MessageDigest/getInstance "SHA-256")]
    (apply str (map #(format "%02x" (bit-and 0xff %))
                    (.digest digest bytes)))))

(defn- check [status reason bound evidence]
  {:status status :reason reason :bound bound :evidence (vec evidence)})

(defn- path-has-symlink? [^Path path]
  (loop [current (.toAbsolutePath (.normalize path))]
    (cond
      (nil? current) false
      (Files/isSymbolicLink current) true
      :else (recur (.getParent current)))))

(defn- safe-rendered-path [^Path output filename]
  (let [relative (Paths/get (str filename) (make-array String 0))
        root (.toAbsolutePath (.normalize output))
        file (.normalize (.resolve root relative))]
    (when (or (.isAbsolute relative)
              (not (.startsWith file root))
              (path-has-symlink? file))
      (throw (ex-info "Unsafe rendered output path in qualification artifact"
                      {:filename filename})))
    file))

(defn recompute-artifact-checks
  "Recompute source/output identity and semantic marker checks from local bytes.
  Stored status fields are never consulted. Missing identity data is blocked."
  [artifact {:keys [source-path output-root current-source-revision expected-pins
                    source-label expected-fixtures current-fixtures
                    expected-host-revision current-host-revision fixture-applicable?
                    dirty-fixtures dirty-host dirty-projection]}]
  (let [source (Paths/get (str source-path) (make-array String 0))
        output (Paths/get (str output-root) (make-array String 0))
        source-hash (:source/file-sha256 artifact)
        actual-source-hash (when (and (Files/isRegularFile source (make-array LinkOption 0))
                                     (not (path-has-symlink? source)))
                             (sha256-file source))
        source-bound (cond
                       (nil? source-hash) (check :blocked "Artifact has no source file hash." "Source bytes are not bound." [])
                       (nil? actual-source-hash) (check :blocked "Current notebook source is unavailable." "Source bytes are not bound." [])
                       (not= source-hash actual-source-hash) (check :fail "Notebook source hash differs from the recorded artifact." "Only the recorded source bytes could be considered." [(or source-label "notebook-source")])
                       (and current-source-revision
                            (not= current-source-revision (:source/revision artifact)))
                       (check :fail "Source revision differs from the requested candidate revision." "Only the recorded source revision could be considered." [(str source)])
                       :else (check :pass "Current source bytes match the recorded identity." "Notebook source identity only." [(or source-label "notebook-source")]))
        output-hashes (get-in artifact [:evaluation/output :sha256])
        output-checks (when (map? output-hashes)
                        (mapv (fn [[filename expected]]
                                (let [file (safe-rendered-path output filename)]
                                  (cond
                                    (not (Files/isRegularFile file (make-array LinkOption 0)))
                                    (check :blocked (str "Rendered output is missing: " filename) "Rendered identity only." [filename])
                                    (not= expected (rendered-file-sha256 file))
                                    (check :fail (str "Rendered output hash mismatch: " filename) "Rendered identity only." [filename])
                                    :else (check :pass (str "Rendered output hash matches: " filename) "Rendered identity only." [filename]))))
                              output-hashes))
        output-bound (cond
                       (empty? output-hashes) (check :blocked "Artifact has no rendered output hashes." "Rendered output is not bound." [])
                       (some #(= :fail (:status %)) output-checks) (check :fail "A rendered output hash failed verification." "Rendered identity only." (mapcat :evidence output-checks))
                       (some #(not= :pass (:status %)) output-checks) (check :blocked "Rendered output verification is incomplete." "Rendered identity only." (mapcat :evidence output-checks))
                       :else (check :pass "All recorded rendered output hashes were recomputed." "Rendered identity only." (mapcat :evidence output-checks)))
        markers (expected-markers (:notebook/id artifact))
        recorded-markers (get-in artifact [:evaluation/output :expected-markers])
        marker-content (or (when (seq output-hashes)
                             (str/join "\n" (for [filename (keys output-hashes)
                                                   :let [file (safe-rendered-path output filename)]
                                                   :when (Files/isRegularFile file (make-array LinkOption 0))]
                                               (slurp (.toFile file)))))
                           "")
        markers-check (cond
                        (empty? markers) (check :blocked "Artifact has no expected semantic markers." "No semantic claim is verified." [])
                        (not= markers recorded-markers) (check :fail "Artifact expected markers differ from trusted runner configuration." "Trusted markers only." [])
                        (some #(not (str/includes? marker-content %)) markers)
                        (check :fail "A required semantic marker is absent from rendered output." "Only listed markers are checked." [])
                        :else (check :pass "All expected markers were found in rendered bytes." "Listed markers only; not economic truth or qualification." []))
        actual-pins (:dependency/source-pins artifact)
        pins-check (cond
                     (nil? expected-pins) (check :blocked "No trusted dependency pin set was supplied." "Dependency identity is unknown." [])
                     (not= expected-pins actual-pins) (check :fail "Artifact dependency pins differ from trusted runtime configuration." "Only configured pins are in scope." [])
                     :else (check :pass "Artifact dependency pins match trusted runtime configuration." "Dependency identity only." []))
        host-check (cond
                     (not fixture-applicable?) (check :not-applicable "Notebook does not use the managed PRF host." "No PRF host is claimed." [])
                     (nil? expected-host-revision) (check :blocked "No trusted PRF-host revision is configured." "Host revision is unknown." [])
                     (nil? current-host-revision) (check :blocked "The managed PRF-host revision is unavailable." "Host revision is unverified." [])
                     (not= expected-host-revision current-host-revision) (check :fail "Managed PRF-host revision differs from the trusted pin." "Only the configured host revision is in scope." [])
                     (not= expected-host-revision (:prf-host/revision artifact)) (check :fail "Artifact PRF-host revision differs from the trusted pin." "Only the configured host revision is in scope." [])
                     :else (check :pass "Artifact and managed PRF-host revisions match the trusted pin." "Host revision identity only." []))
        host-tree-check (cond
                          (not fixture-applicable?) (check :not-applicable "Notebook does not use the managed PRF host." "No PRF host working tree is claimed." [])
                          (nil? dirty-host) (check :blocked "Managed PRF-host working-tree status is unavailable." "Host checkout cleanliness is unverified." [])
                          (seq dirty-host) (check :fail "Managed PRF-host has tracked or untracked nonignored changes." "Only a clean pinned host checkout is in scope." dirty-host)
                          :else (check :pass "Managed PRF-host has no tracked or untracked nonignored changes." "Host checkout cleanliness only." []))
        source-projection-check (cond
                                  (not fixture-applicable?) (check :not-applicable "Notebook does not use the managed PRF host source projection." "No PRF host source is claimed." [])
                                  (nil? dirty-projection) (check :blocked "Managed PRF-host source projection status is unavailable." "Projected source cleanliness is unverified." [])
                                  (seq dirty-projection) (check :fail "Managed PRF-host source projection has modified, untracked, or ignored inputs." "Only clean pinned source projection roots are in scope." dirty-projection)
                                  :else (check :pass "Managed PRF-host source projection has no modified, untracked, or ignored inputs." "Projected source cleanliness only." []))
        fixtures-check (cond
                         (not fixture-applicable?) (check :not-applicable "Notebook does not depend on PRF-host fixtures." "No host fixture claim is made." [])
                         (nil? expected-fixtures) (check :blocked "No trusted fixture blob identities are configured." "Fixture identity is unknown." [])
                         (nil? current-fixtures) (check :blocked "Managed PRF-host fixture blobs could not be read." "Fixture identity is unverified." [])
                         (seq dirty-fixtures) (check :fail "Managed PRF-host fixture paths have working-tree changes." "Only clean committed fixture paths are in scope." dirty-fixtures)
                         (nil? (:fixture/identities artifact)) (check :blocked "Artifact has no retained fixture identities." "No fixture identity claim is accepted." [])
                         (not= expected-fixtures current-fixtures) (check :fail "Current managed PRF-host fixture blobs differ from trusted configuration." "Only configured fixture blobs are in scope." (keys expected-fixtures))
                         (not= expected-fixtures (:fixture/identities artifact)) (check :fail "Artifact fixture identities differ from trusted configuration." "Only configured fixture blobs are in scope." (keys expected-fixtures))
                         :else (check :pass "Artifact and current managed PRF-host fixture blobs match trusted configuration." "Fixture identity only." (keys expected-fixtures)))]
    {:source-binding source-bound
     :rendered-integrity output-bound
     :semantic-markers markers-check
     :dependency-pins pins-check
     :prf-host-revision host-check
     :prf-host-working-tree host-tree-check
     :prf-host-source-projection source-projection-check
     :fixture-identities fixtures-check}))

(defn- project-artifact
  "Project dimensions from recomputed checks, not status labels stored in artifact."
  [artifact checks claim-bound]
  (let [identity-checks (select-keys checks [:source-binding :rendered-integrity
                                             :semantic-markers :dependency-pins
                                             :prf-host-revision :prf-host-working-tree
                                             :prf-host-source-projection :fixture-identities])
        check-values (vals identity-checks)
        identity-status (cond
                          (some #(= :fail (:status %)) check-values) :fail
                          (some #(not (contains? #{:pass :not-applicable} (:status %))) check-values) :blocked
                          :else :pass)
        identity-reason (case identity-status
                          :fail "One or more recomputed identity checks failed."
                          :blocked "One or more required identity checks are missing or incomplete."
                          "Recomputed applicable source, output, marker, dependency and fixture identity checks passed.")
        not-run (fn [dimension]
                  (check :not-run
                         (str "No independent evidence was supplied for " (name dimension) ".")
                         claim-bound []))]
    {:claim/bound claim-bound
     :dimensions
     (into {}
           (map (fn [dimension]
                  [dimension
                   (if (= dimension :structural-integrity-binding-semantic-verification)
                     (check identity-status identity-reason claim-bound
                            (mapcat :evidence check-values))
                     (not-run dimension))]))
           dimensions)
     :evidence/checks identity-checks
     :source/revision (:source/revision artifact)
     :source/file-sha256 (:source/file-sha256 artifact)
     :prf-host/revision (:prf-host/revision artifact)
     :fixture/identities (:fixture/identities artifact)
     :dependency/source-pins (:dependency/source-pins artifact)
     :rendered/output-sha256 (get-in artifact [:evaluation/output :sha256])
     :notebook/id (:notebook/id artifact)}))

(defn export-decision
  "Fail-closed export decision. The qualification projection is recomputed from
  artifact bytes; any stored qualification/release labels are ignored."
  [{:keys [artifact context scope claim-bound classification]}]
  (let [checks (recompute-artifact-checks artifact context)
        projection (project-artifact artifact checks claim-bound)
        shape-errors (qualification-shape-errors projection)]
    (cond
      (seq shape-errors)
      {:allowed? false :status :blocked :reason :invalid-projection
       :errors shape-errors}

      (= scope :qualified)
      (if (qualified? projection)
        {:allowed? true :status :qualified :projection projection}
        {:allowed? false :status :not-qualified
         :reason :required-dimension-not-passed
         :dimensions (into {} (map (fn [[k v]] [k (:status v)]))
                           (:dimensions projection))
         :projection projection})

      (= scope :illustrative)
      (cond
        (some #(= :fail (:status %)) (vals checks))
        {:allowed? false :status :blocked :reason :artifact-integrity-failed
         :projection projection}

        (not (contains? #{:pass :not-applicable}
                        (:status (:fixture-identities checks))))
        {:allowed? false :status :blocked :reason :fixture-identities-unverified
         :projection projection}

        (not (contains? #{:pass :not-applicable}
                        (:status (:prf-host-revision checks))))
        {:allowed? false :status :blocked :reason :prf-host-revision-unverified
         :projection projection}

        (not (contains? #{:pass :not-applicable}
                        (:status (:prf-host-working-tree checks))))
        {:allowed? false :status :blocked :reason :prf-host-working-tree-not-clean
         :projection projection}

        (not (contains? #{:pass :not-applicable}
                        (:status (:prf-host-source-projection checks))))
        {:allowed? false :status :blocked :reason :prf-host-source-projection-not-clean
         :projection projection}

        (not (contains? #{:pass :not-applicable}
                        (:status (:dependency-pins checks))))
        {:allowed? false :status :blocked :reason :dependency-pins-unverified
         :projection projection}

        :else
        (if (and (string? claim-bound) (not (str/blank? claim-bound))
               (string? classification) (not (str/blank? classification)))
          {:allowed? true :status :illustrative-not-qualified
           :claim/bound claim-bound :claim/classification classification
           :projection projection}
          {:allowed? false :status :blocked :reason :missing-illustrative-scope}))

      :else
      {:allowed? false :status :blocked :reason :unknown-export-scope})))

