(ns prf.notebooks.runner-test
  (:require [clojure.edn :as edn]
            [clojure.data.json :as json]
            [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [prf.notebooks.navigation :as notebook-navigation]
            [prf.notebooks.progression :as progression]
            [prf.notebooks.simulation :as simulation]
            [prf.notebooks.runner :as runner])
  (:import [java.nio.file Files Path Paths StandardOpenOption]
           [java.nio.file.attribute FileAttribute]
           [java.security MessageDigest]
           [java.util.jar JarEntry JarOutputStream]))

(defn- temp-dir []
  (Files/createTempDirectory "prf-notebooks-test-" (make-array FileAttribute 0)))

(defn- write-source! [^Path root relative-path source]
  (let [path (.resolve root relative-path)]
    (Files/createDirectories (.getParent path) (make-array FileAttribute 0))
    (spit (.toFile path) source)
    path))

(defn- sha256-file [^Path path]
  (let [digest (.digest (MessageDigest/getInstance "SHA-256")
                        (Files/readAllBytes path))]
    (apply str (map #(format "%02x" (bit-and 0xff %)) digest))))

(defn- nested-maps [value]
  (cond
    (map? value) (cons value (mapcat nested-maps (vals value)))
    (coll? value) (mapcat nested-maps value)
    :else []))

(defn- reference-fixture-record [{:keys [family/id path]}]
  (let [fixture-path (.resolve runner/repo-root path)
        fixture (when (Files/exists fixture-path
                                   (make-array java.nio.file.LinkOption 0))
                  (edn/read-string (slurp (.toFile fixture-path))))]
    (when (map? fixture)
      (or (some #(when (= id (:family/id %)) %)
                (:families fixture))
          (when (or (= id (:family/id fixture))
                    (= id (:fixture/id fixture)))
            fixture)))))

(defn- reference-fixture-valid? [{:keys [family/id status sha256] :as entry}]
  (let [fixture-path (.resolve runner/repo-root (:path entry))
        source-fixture (when (Files/exists fixture-path
                                           (make-array java.nio.file.LinkOption 0))
                         (edn/read-string (slurp (.toFile fixture-path))))
        family (reference-fixture-record entry)
        source-status (or (:family/status family) (:fixture/status family))]
    (and family
         (or (= id (:family/id family))
             (= id (:fixture/id family)))
         (= sha256 (sha256-file fixture-path))
         (= status source-status)
         (or (not= "prf-notebooks" (get-in source-fixture [:source :repository]))
             (every? (fn [{artifact-path :path expected-sha :sha256}]
                       (= expected-sha
                          (sha256-file (.resolve runner/repo-root artifact-path))))
                     (get-in source-fixture [:source :artifacts]))))))

(defn- reference-source-root [{:keys [repository revision]}]
  (let [repository (some-> repository (str/replace #"\.git$" ""))
        profiles [{:url "https://github.com/protocol-robustness/protocol-robustness-framework"
                   :revision (get-in runner/config [:prf-host :git/sha])
                   :root (runner/host-path)}
                  {:url "https://github.com/protocol-robustness/prf-pro-rata-allocation"
                   :revision (get-in runner/config [:packages :allocation :git/sha])
                   :root (runner/managed-path :allocation)}
                  {:url "https://github.com/protocol-robustness/prf-canonical"
                   :revision (get-in runner/config [:packages :canonical :git/sha])
                   :root (runner/managed-path :canonical)}
                  {:url "https://github.com/Sew-Protocol/prf-sew-model-extensions"
                   :revision (get-in runner/config [:external-applications :sew :git/sha])
                   :root (runner/external-application-path)}]
        profile (some #(when (= repository (:url %)) %) profiles)]
    (cond
      (= repository "prf-notebooks") runner/repo-root
      (and profile (= revision (:revision profile))) (:root profile)
      :else nil)))

(defn- reference-source-artifacts [{:keys [source]}]
  (when source
    (cond-> (vec (:artifacts source))
      (:manifest source) (conj (:manifest source)))))

(defn- reference-artifact-digest-results [repository revision artifacts]
  (let [root (reference-source-root {:repository repository :revision revision})]
    {:checkout? (some? root)
     :revision-matches? (or (= repository "prf-notebooks")
                            (and root
                                 (= revision
                                    (runner/command-output ["git" "rev-parse" "HEAD"] root))))
     :checkout-clean? (or (= repository "prf-notebooks")
                          (and root
                               (empty? (runner/command-output ["git" "status" "--porcelain"]
                                                              root))))
     :artifacts
     (mapv (fn [{:keys [path sha256] :as artifact}]
             (let [artifact-path (when root (.resolve ^Path root path))
                   exists? (and artifact-path
                                (Files/exists artifact-path
                                              (make-array java.nio.file.LinkOption 0)))]
               (assoc artifact
                      :exists? exists?
                      :digest-matches? (and exists? (= sha256 (sha256-file artifact-path))))))
           (filter #(and (:path %) (:sha256 %)) artifacts))}))

(defn- write-namespace! [^Path root relative-path]
  (write-source! root relative-path "(ns prf.canonical.fixture)\n"))

(defn- write-namespace-jar! [^Path path relative-path]
  (Files/createDirectories (.getParent path) (make-array FileAttribute 0))
  (with-open [jar (JarOutputStream. (Files/newOutputStream
                                     path (into-array java.nio.file.OpenOption
                                                      [StandardOpenOption/CREATE
                                                       StandardOpenOption/TRUNCATE_EXISTING
                                                       StandardOpenOption/WRITE])))]
    (.putNextEntry jar (JarEntry. relative-path))
    (.write jar (.getBytes "(ns prf.canonical.fixture)\n" "UTF-8"))
    (.closeEntry jar))
  path)

(deftest registered-notebooks-have-executable-sources
  (is (empty? (runner/registry-source-errors runner/repo-root runner/registry)))
  (is (= (set (keys runner/by-id)) (set (keys (:notebooks runner/config)))))
  (is (not (contains? runner/by-id :workbench-production)))
  (is (some #(= :workbench-production (:id %))
            (:archived-notebooks runner/registry))))

(deftest visitor-catalogue-hides-notebooks-needing-review
  (let [entries [{:id :ready :status :verified}
                 {:id :partial :status :partial}
                 {:id :draft :status :draft}
                 {:id :review :status :requires-review}
                 {:id :failed :status :failed}
                 {:id :stale :status :stale}]]
    (is (= [:ready :partial :draft]
           (mapv :id (notebook-navigation/visitor-notebooks
                      {:notebooks entries}))))))

(deftest modernisation-inventory-covers-every-runnable-registry-entry
  (let [inventory (edn/read-string
                   (slurp (.toFile (.resolve runner/repo-root
                                            "data/notebook-modernisation-v1.edn"))))
        entries (:entries inventory)
        entry-ids (map :id entries)
        dispositions #{:retain :migrate :consolidate :reclassify :archive}
        domains #{:prf-foundations :prf-reference-applications :research-assurance
                  :external-application :engineering-workbench}]
    (is (= "prf.notebook-modernisation-inventory.v1"
           (:inventory/schema inventory)))
    (is (= (set (keys runner/by-id)) (set entry-ids)))
    (is (= (count entry-ids) (count (distinct entry-ids))))
    (is (every? (fn [entry]
                  (let [registry-entry (get runner/by-id (:id entry))]
                    (and (= (:registry-status entry) (:status registry-entry))
                         (= (:dependency-class entry)
                            (get-in runner/config [:notebooks (:id entry)]))
                         (= (boolean (:featured? entry))
                            (boolean (get-in registry-entry
                                             [:presentation :featured?]))))))
                entries)
        "inventory status, runtime class and featured flag match their registries")
    (is (every? #(contains? dispositions (:disposition %)) entries))
    (is (every? #(contains? domains (:domain %)) entries))
    (is (every? #(keyword? (:semantic-owner %)) entries))
    (is (every? #(and (keyword? (:dependency-owner %))
                      (keyword? (:evidence-owner %))
                      (= :provisional-pending-owner-confirmation (:owner-status %)))
                entries))
    (is (every? #(contains? #{:standalone :package-dependent :prf-hosted
                              :external-application}
                            (:dependency-class %)) entries))
    (is (every? #(contains? #{:not-revalidated-against-current-runtime
                              :local-build-passed
                              :local-build-passed-external-profile
                              :local-build-failed-missing-sew-namespace
                              :local-build-failed-missing-sew-invariant-scenarios}
                            (:validation-status %)) entries))
    (is (= 55 (count (filter #(= :local-build-passed (:validation-status %)) entries))))
    (is (= 11 (count (filter #(= :local-build-passed-external-profile
                               (:validation-status %)) entries))))
    (is (= 0 (count (filter #(= :not-revalidated-against-current-runtime
                                 (:validation-status %)) entries))))
    (is (= 1 (count (filter #(contains? #{:local-build-failed-missing-sew-namespace
                                          :local-build-failed-missing-sew-invariant-scenarios}
                                        (:validation-status %))
                              entries))))
    (is (every? #(= :local-build-passed
                    (:validation-status (some (fn [entry]
                                                (when (= % (:id entry)) entry))
                                              entries)))
                [:demo-short-circuit :demo-not-admitted :demo-reorder-chain
                 :allocation-activation]))
    (let [entry (first (filter #(= :research-resolution (:id %)) entries))
          record (edn/read-string
                  (slurp (.toFile (.resolve runner/repo-root
                                           "qualifications/research-resolution.edn"))))]
      (is (= :local-build-passed (:validation-status entry)))
      (is (= :passed (:evaluation/status record)))
      (is (= (:source/notebook-sha256 record)
             (sha256-file (.resolve runner/repo-root (:source-path entry)))))
      (is (= (:source/runner-sha256 record)
             (sha256-file (.resolve runner/repo-root "src/prf/notebooks/runner.clj"))))
      (is (= (:source/registry-sha256 record)
             (sha256-file (.resolve runner/repo-root "data/notebooks.edn"))))
      (is (= (:source/runtime-lock-sha256 record)
             (sha256-file (.resolve runner/repo-root "data/notebook-runtime.edn"))))
      (is (= "1b78c9a1d18be920539a40eb10130a3428a66376"
             (:prf-host/revision record))))
    (is (every? #(or (not (:featured? %))
                     (and (:dependency-owner %) (:evidence-owner %))) entries))
    (is (= :not-qualified (:runtime/release-status inventory)))
    (is (= :local-build-passed-external-profile
           (:validation-status (first (filter #(= :ef-demo-pro-rata-allocation
                                                 (:id %)) entries))))
        "the Sew notebook is validated only under its explicit pinned external profile")
    (is (= :local-build-failed-missing-sew-invariant-scenarios
           (:validation-status (first (filter #(= :report (:id %)) entries))))
        "the latest report attempt fails closed on its missing Sew namespace")
    (is (= :requires-review (:status (get runner/by-id :report))))
    (is (= "notebooks/blocked/report.clj" (:path (get runner/by-id :report))))
    (is (= "notebooks/external/ef_demo_pro_rata_allocation.clj"
           (:path (get runner/by-id :ef-demo-pro-rata-allocation))))
    (let [attempt (edn/read-string
                   (slurp (.toFile (.resolve runner/repo-root
                                            "qualifications/ef-demo-pro-rata-allocation.edn"))))]
      (is (= :passed (:evaluation/status attempt)))
      (is (= :external-application (:notebook/class attempt)))
      (is (= "ec84dc9831329a77bdf3a23d720c167fb83314f6"
             (get-in attempt [:dependency/source-pins :sew-model-extensions])))
      (is (= "4c4b9ac4b3bbbac3e44a47cb4df7d5197bee7dc3"
             (get-in attempt [:dependency/source-pins :prf-host])))
      (is (= (:source/notebook-sha256 attempt)
             (sha256-file (.resolve runner/repo-root (:notebook/path attempt))))))
    (let [attempt (edn/read-string
                   (slurp (.toFile (.resolve runner/repo-root
                                            "qualifications/report-current-attempt.edn"))))]
      (is (= :failed (:attempt/status attempt)))
      (is (= "1b78c9a1d18be920539a40eb10130a3428a66376"
             (:prf-host/revision attempt)))
      (is (= "4f9dc26a230d4b19ff4c86ca1a6e8aa89826c5940402ba72ec90744ae16e1c2c"
             (:source/notebook-sha256 attempt)))
      (is (= (:source/notebook-sha256 attempt)
             (sha256-file (.resolve runner/repo-root (:notebook/path attempt))))))
    (is (true? (get-in inventory [:archive-policy
                                  :preserve-source-in-version-control?])))))

(deftest modernisation-inventory-classifies-direct-sew-api-consumers
  (let [inventory (edn/read-string
                   (slurp (.toFile (.resolve runner/repo-root
                                            "data/notebook-modernisation-v1.edn"))))
        consumers (filter (fn [{:keys [source-path]}]
                            (.contains (slurp (.toFile (.resolve runner/repo-root
                                                               source-path)))
                                       "resolver-sim.protocols.sew"))
                          (:entries inventory))
        expected-ids #{:appeal-analysis :appealed-escrow-walkthrough
                       :dispute-resolution :ef-demo-dispute-refund
                       :ef-demo-pro-rata-allocation :not-governance
                       :pro-rata-allocation-result :security-validation-notebook
                       :state-after-assurance-workbench :workbench-v2
                       :world-structure-workbench}]
    (is (= expected-ids (set (map :id consumers))))
    (is (every? #(and (= :external-application (:dependency-class %))
                      (= :sew-application (:dependency-owner %))
                      (= :external-application (:domain %))
                      (= :sew-application (:semantic-owner %)))
                consumers))))

(deftest featured-notebooks-have-current-source-bound-qualification-records
  (let [featured (filter #(get-in % [:presentation :featured?])
                         (:notebooks runner/registry))
        runner-sha (sha256-file (.resolve runner/repo-root
                                          "src/prf/notebooks/runner.clj"))
        registry-sha (sha256-file (.resolve runner/repo-root "data/notebooks.edn"))
        runtime-sha (sha256-file (.resolve runner/repo-root "data/notebook-runtime.edn"))]
    (is (seq featured))
    (doseq [{:keys [id path]} featured]
      (let [record-path (.resolve runner/repo-root
                                  (str "qualifications/" (name id) ".edn"))
            record (edn/read-string (slurp (.toFile record-path)))
            dependency-class (get-in runner/config [:notebooks id])]
        (is (= :passed (:evaluation/status record)) (name id))
        (is (= dependency-class (:notebook/class record)) (name id))
        (is (= (sha256-file (.resolve runner/repo-root path))
               (:source/notebook-sha256 record)) (name id))
        (is (= runner-sha (:source/runner-sha256 record)) (name id))
        (is (= registry-sha (:source/registry-sha256 record)) (name id))
        (is (= runtime-sha (:source/runtime-lock-sha256 record)) (name id))
        (case dependency-class
          :prf-hosted
          (is (= (get-in runner/config [:prf-host :git/sha])
                 (get-in record [:dependency/source-pins :prf-host])) (name id))

          :external-application
          (do
            (is (= (get-in runner/config [:prf-host :git/sha])
                   (get-in record [:dependency/source-pins :prf-host])) (name id))
            (is (= (get-in runner/config [:external-applications :sew :git/sha])
                   (get-in record [:dependency/source-pins :sew-model-extensions]))
                (name id)))

          :package-dependent
          (do
            (is (= (get-in runner/config [:packages :canonical :git/sha])
                   (get-in record [:dependency/source-pins :canonical])) (name id))
            (is (= (get-in runner/config [:packages :allocation :git/sha])
                   (get-in record [:dependency/source-pins :allocation])) (name id))
            (is (nil? (:prf-host/revision record)) (name id))
            (is (not-any? #(str/includes? % "resolver_sim/protocols/sew")
                          (:dependency/classpath record)) (name id)))

          nil)))))

(deftest external-application-notebooks-have-current-source-bound-records
  (let [external-ids (into #{} (keep (fn [[id class]]
                                       (when (= :external-application class) id)))
                           (get runner/config :notebooks))
        runner-sha (sha256-file (.resolve runner/repo-root
                                          "src/prf/notebooks/runner.clj"))
        registry-sha (sha256-file (.resolve runner/repo-root "data/notebooks.edn"))
        runtime-sha (sha256-file (.resolve runner/repo-root "data/notebook-runtime.edn"))]
    (is (= #{:appealed-escrow-walkthrough :ef-demo-pro-rata-allocation
             :pro-rata-allocation-result :appeal-analysis :not-governance
             :workbench-v2 :world-structure-workbench
             :security-validation-notebook :ef-demo-dispute-refund
             :state-after-assurance-workbench :dispute-resolution}
           external-ids))
    (doseq [id external-ids]
      (let [entry (some #(when (= id (:id %)) %) (:notebooks runner/registry))
            record (edn/read-string
                    (slurp (.toFile (.resolve runner/repo-root
                                              (str "qualifications/" (name id) ".edn")))))]
        (is (= :passed (:evaluation/status record)) (name id))
        (is (= :external-application (:notebook/class record)) (name id))
        (is (= (sha256-file (.resolve runner/repo-root (:path entry)))
               (:source/notebook-sha256 record)) (name id))
        (is (= runner-sha (:source/runner-sha256 record)) (name id))
        (is (= registry-sha (:source/registry-sha256 record)) (name id))
        (is (= runtime-sha (:source/runtime-lock-sha256 record)) (name id))
        (is (= (get-in runner/config [:external-applications :sew :git/sha])
               (get-in record [:dependency/source-pins :sew-model-extensions]))
            (name id))
        (is (= (get-in runner/config [:external-applications :sew :prf-core :git/sha])
               (get-in record [:dependency/source-pins :prf-host]))
            (name id))))))

(deftest release-candidate-summary-matches-the-notebook-inventory
  (let [release (edn/read-string (slurp (.toFile (.resolve runner/repo-root "RELEASE.edn"))))
        inventory (edn/read-string
                   (slurp (.toFile (.resolve runner/repo-root
                                            "data/notebook-modernisation-v1.edn"))))
        statuses (frequencies (map :validation-status (:entries inventory)))
        runtime (:runtime/candidate release)
        summary (:registry-summary runtime)]
    (is (= :not-qualified (:release/status release)))
    (is (false? (:registry/published? release)))
    (is (= (count (:entries inventory)) (:runnable summary)))
    (is (= (count (filter :featured? (:entries inventory))) (:featured summary)))
    (is (= 13 (:featured-current-local-build-passes summary)))
    (is (= (get statuses :local-build-passed)
           (:standard-local-build-passes summary)))
    (is (= (get statuses :local-build-passed-external-profile)
           (:external-profile-local-build-passes summary)))
    (is (= (+ (get statuses :local-build-failed-missing-sew-invariant-scenarios 0)
              (get statuses :local-build-failed-missing-sew-namespace 0))
           (:current-local-build-failures summary)))
    (is (= (get statuses :not-revalidated-against-current-runtime 0)
           (:not-revalidated summary)))
    (is (= (get-in runner/config [:external-applications :sew :git/sha])
           (get-in runtime [:external-applications :sew :revision])))
    (is (= (get-in runner/config [:external-applications :sew :packages])
           (get-in runtime [:external-applications :sew :packages])))
    (is (= :not-qualified
           (get-in release [:runtime/candidate :featured-qualification :public-publication])))))

(deftest research-lab-homepage-has-a-current-render-qualification
  (let [record (edn/read-string
                (slurp (.toFile (.resolve runner/repo-root
                                         "qualifications/research-lab-homepage.edn"))))
        output (:evaluation/output record)]
    (is (= :research-lab-homepage (:notebook/id record)))
    (is (= :passed (:evaluation/status record)))
    (is (= "notebooks/index.clj" (:notebook/path record)))
    (is (= (sha256-file (.resolve runner/repo-root "notebooks/index.clj"))
           (:source/notebook-sha256 record)))
    (is (= (sha256-file (.resolve runner/repo-root "src/prf/notebooks/runner.clj"))
           (:source/runner-sha256 record)))
    (is (= (sha256-file (.resolve runner/repo-root "data/notebooks.edn"))
           (:source/registry-sha256 record)))
    (is (= (sha256-file (.resolve runner/repo-root "data/notebook-runtime.edn"))
           (:source/runtime-lock-sha256 record)))
    (is (= "1b78c9a1d18be920539a40eb10130a3428a66376"
           (get-in record [:dependency/source-pins :prf-host])))
    (is (= #{"PRF Research Lab"
             "Manifest and use-case"
             "Follow the money"
             "Simulation and adversarial modelling"
             "Independent research"
             "Transactions and effects"}
           (set (:expected-markers output))))
    (is (:markers-found? output))))

(deftest reference-fixture-index-points-to-existing-unique-family-records
  (let [index (edn/read-string
               (slurp (.toFile (.resolve runner/repo-root
                                        "data/reference-fixtures/index-v1.edn"))))
        families (:families index)
        family-ids (map :family/id families)]
    (is (= "prf.notebook-reference-fixture-index.v1" (:index/schema index)))
    (is (= :partial (:index/status index)))
    (is (= (count family-ids) (count (distinct family-ids))))
    (is (every? reference-fixture-valid? families))
    (is (= #{:fx-01-transacting-and-economic-effects
             :fx-02-multi-actor-pro-rata
             :fx-03-manifest-defined-applications
             :fx-04-protected-capital-and-withdrawal
             :fx-05-independent-examination
             :fx-06-research-economics-and-accountability
             :fx-07-incident-based-forensic-examination
             :fx-08-cross-application-capability
             :fx-09-sew-external-application}
           (set family-ids)))
    (is (empty? (:deferred-families index))))
  (let [fixture (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/cross-application-capability-v1.edn"))))
        applications (:applications fixture)
        sew (nth applications 2)]
    (is (= :cross-application-pro-rata-capability-001 (:fixture/id fixture)))
    (is (= [:financial-shortfall :research-shortfall-pilot :sew-slash-economics]
           (mapv :application/id applications)))
    (is (= "1b78c9a1d18be920539a40eb10130a3428a66376"
           (get-in fixture [:shared-capability :host-revision])))
    (is (= :not-compatible-with-sew-declared-prf-core
           (:standard-host-runtime-status sew)))
    (is (= :passed-locally-with-declared-prf-core
           (:external-profile-status sew)))
    (is (= "4c4b9ac4b3bbbac3e44a47cb4df7d5197bee7dc3"
           (:external-profile-prf-core-revision sew)))
    (is (= "https://github.com/Sew-Protocol/prf-sew-model-extensions.git"
           (:repository sew)))
    (is (= {:status :passed-locally :tests 6 :assertions 35
            :scope :source-pinned-adapter-package}
           (select-keys (:separate-package-test sew)
                        [:status :tests :assertions :scope])))
    (is (false? (get-in fixture [:boundaries :sew-hosted-runtime-qualified?]))))
  (let [fixture (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/sew-external-application-v1.edn"))))]
    (is (= :fx-09-sew-external-application (:family/id fixture)))
    (is (= "https://github.com/Sew-Protocol/prf-sew-model-extensions.git"
           (get-in fixture [:source :repository])))
    (is (= "ec84dc9831329a77bdf3a23d720c167fb83314f6"
           (get-in fixture [:source :revision])))
    (is (= "647e787bda8c712830efdd388e9132d15654191c66b380fc62a99758c2c0b06c"
           (get-in fixture [:source :artifacts 0 :sha256])))
    (is (= "78106d743324502eaea3c24d57f17d6bde13fe529a43f140850c39c24c8d3397"
           (get-in fixture [:source :artifacts 1 :sha256])))
    (is (= :sew-pro-rata-slashing-adapter
           (get-in fixture [:source :artifacts 2 :artifact/id])))
    (is (= "f35f5af83832feeb9d3a31d62f28ba495fe7980fe795e4647a0eb6715ef7ecec"
           (get-in fixture [:source :artifacts 2 :sha256])))
    (is (= :sew-pro-rata-evidence-adapter
           (get-in fixture [:source :artifacts 3 :artifact/id])))
    (is (= "4a8a7977d74ce581f485e1417782e808a69b93bc88232022eb82afb656543a34"
           (get-in fixture [:source :artifacts 3 :sha256])))
    (is (= :sew-yield-integration
           (get-in fixture [:source :artifacts 4 :artifact/id])))
    (is (= "391416891782b081433247d72f1e0f5305f3d27d20439406ec28deef592b8601"
           (get-in fixture [:source :artifacts 4 :sha256])))
    (is (= :sew-escalation-economics-model
           (get-in fixture [:source :artifacts 5 :artifact/id])))
    (is (= "6532a37fc0acad691aa16d95e125b2aa448770d1d9c7069b00a716e5c90ba070"
           (get-in fixture [:source :artifacts 5 :sha256])))
    (is (= "extensions/sew-yield-integration"
           (get-in runner/config [:external-applications :sew :packages :yield-integration])))
    (is (= :external-application
           (get-in runner/config [:notebooks :appealed-escrow-walkthrough])))
    (is (= :external-application
           (get-in runner/config [:notebooks :appeal-analysis])))
    (is (= "extensions/sew-research-models"
           (get-in runner/config [:external-applications :sew :packages :research-models])))
    (is (= (get-in fixture [:relationships 0 :sha256])
           (sha256-file (.resolve runner/repo-root
                                 "data/reference-fixtures/cross-application-capability-v1.edn"))))
    (is (= :not-qualified (get-in fixture [:qualification :notebook-host-runtime])))
    (is (true? (get-in fixture [:qualification :standard-host-prf-core-pin-differs?])))
    (is (= 11 (get-in fixture [:qualification :external-profile-passing-notebooks]))))
  (let [catalog (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/pro-rata-v1.edn"))))
        family (first (:families catalog))
        policy-vector (some #(when (= :policy-outcome-conformance-v1
                                     (:fixture/id %)) %)
                            (:fixtures family))
        multi-funder (first (:composition-fixtures catalog))
        multi-funder-path (.resolve runner/repo-root (:path multi-funder))
        multi-funder-fixture (edn/read-string (slurp (.toFile multi-funder-path)))
        expectation-entry (:expectations multi-funder)
        expectation-path (.resolve runner/repo-root (:path expectation-entry))
        expectation (edn/read-string (slurp (.toFile expectation-path)))
        fragmented (some #(when (= :fragmented-funding-rounding-001
                                   (:fixture/id %)) %)
                         (:composition-fixtures catalog))
        fragmented-path (.resolve runner/repo-root (:path fragmented))
        fragmented-fixture (edn/read-string (slurp (.toFile fragmented-path)))
        fragmented-expectation-entry (:expectations fragmented)
        fragmented-expectation-path
        (.resolve runner/repo-root (:path fragmented-expectation-entry))
        fragmented-expectation
        (edn/read-string (slurp (.toFile fragmented-expectation-path)))]
    (is (= "prf.notebook-reference-fixture-catalog.v1" (:catalog/schema catalog)))
    (is (= :partial (:family/status family)))
    (is (some #{:canonical-encoding} (:covered-scope family)))
    (is (contains? (:fixture-categories catalog) :canonical-encoding))
    (is (empty? (get-in catalog [:coverage :deferred-families])))
    (is (= 4 (count (get-in catalog [:related-application-evidence :artifacts]))))
    (is (= "vectors/policy-outcome-conformance-v1.edn" (:path policy-vector)))
    (is (= "ff618c6d661e2217f6203a0f758b62c739a6fad5b332c2f36c4019630aafbc46"
           (:sha256 policy-vector)))
    (is (some #(and (= :cross-policy-outcome-suite (:relation %))
                    (= :allocation-rounding-001 (:related-to %)))
              (:relationships policy-vector)))
    (let [canonical-encodings (filter #(some #{:canonical-encoding} (:categories %))
                                      (:fixtures family))]
      (is (= 5 (count canonical-encodings)))
      (is (every? #(some (fn [relationship]
                           (and (= :canonical-result-for (:relation relationship))
                                (:related-to relationship)))
                         (:relationships %))
                  canonical-encodings)))
    (is (= :fx-02-multi-actor-pro-rata (:family/id multi-funder)))
    (is (= (:fixture/id multi-funder) (:fixture/id multi-funder-fixture)))
    (is (= (:sha256 multi-funder) (sha256-file multi-funder-path)))
    (is (not (contains? multi-funder-fixture :expected)))
    (is (= (:fixture/id multi-funder-fixture) (:fixture/id expectation)))
    (is (= (:sha256 expectation-entry) (sha256-file expectation-path)))
    (is (= (get-in multi-funder-fixture [:allocator-request :available])
           (reduce + 0 (map :contribution (:funders multi-funder-fixture)))))
    (is (= :fragmented-funding-rounding-001 (:fixture/id fragmented)))
    (is (= (:fixture/id fragmented) (:fixture/id fragmented-fixture)))
    (is (= (:sha256 fragmented) (sha256-file fragmented-path)))
    (is (= (:sha256 fragmented-expectation-entry)
           (sha256-file fragmented-expectation-path)))
    (is (= (:fixture/id fragmented-fixture) (:fixture/id fragmented-expectation)))
    (is (= 3 (count (:fragmented-requests fragmented-fixture))))
    (is (= 3 (get-in fragmented-expectation [:expected :contribution-total])))))

(deftest indexed-reference-fixtures-verify-pinned-source-artifact-bytes
  (let [index (edn/read-string
               (slurp (.toFile (.resolve runner/repo-root
                                        "data/reference-fixtures/index-v1.edn"))))]
    (doseq [entry (:families index)
            :let [fixture (reference-fixture-record entry)
                  source (:source fixture)
                  artifacts (reference-source-artifacts fixture)
                  source-root (when (seq artifacts) (reference-source-root source))]
            :when (seq artifacts)]
      (is source-root
          (str "No checkout for pinned source " (:repository source)
               " at " (:revision source)))
      (when source-root
        (doseq [{:keys [path sha256 artifact/id]} artifacts]
          (let [artifact-path (.resolve ^Path source-root path)]
            (is (Files/exists artifact-path (make-array java.nio.file.LinkOption 0))
                (str "Missing pinned source artifact " id " at " artifact-path))
            (when (Files/exists artifact-path (make-array java.nio.file.LinkOption 0))
              (is (= sha256 (sha256-file artifact-path))
                  (str "Pinned source digest changed for " id " at " artifact-path)))))))))

(deftest manifest-fixture-pins-its-notebook-and-render-receipt
  (let [fixture (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/manifest-application-v1.edn"))))
        artifacts (get-in fixture [:presentation :artifacts])
        notebook (some #(when (= :manifest-to-outcome-notebook (:artifact/id %)) %)
                       artifacts)
        render (some #(when (= :manifest-to-outcome-render (:artifact/id %)) %)
                     artifacts)
        render-path (.resolve runner/repo-root (:path render))
        receipt (edn/read-string (slurp (.toFile render-path)))]
    (is (every? (fn [{:keys [path sha256]}]
                  (= sha256 (sha256-file (.resolve runner/repo-root path))))
                artifacts))
    (is (= :fx-03-manifest-defined-pro-rata-application (:fixture/id fixture)))
    (is (= (:sha256 notebook) (:source/notebook-sha256 receipt)))
    (is (= :passed (:evaluation/status receipt)))
    (is (some #(and (= :presented-by (:relation %))
                    (= (:fixture/id fixture) (:fixture/id %))
                    (= :manifest-to-outcome-notebook (:artifact/id %)))
              (get-in fixture [:presentation :relationships])))))

(deftest reference-fixture-relationships-resolve-to-declared-identities
  (let [fixture-root (.toFile (.resolve runner/repo-root "data/reference-fixtures"))
        files (filter #(.endsWith (.getName %) ".edn") (.listFiles fixture-root))
        documents (mapv #(edn/read-string (slurp %)) files)
        nodes (mapcat nested-maps documents)
        identities (set (mapcat (juxt :fixture/id :artifact/id :history/id) nodes))
        relationships (filter #(and (:relation %) (:related-to %) ) nodes)
        unresolved (remove #(contains? identities (:related-to %))
                           relationships)]
    (is (empty? unresolved)
        (pr-str (map #(select-keys % [:fixture/id :artifact/id
                                      :related-to :relation])
                     unresolved)))
    (is (some #(and (= :same-net-effects-different-history (:relation %))
                    (= :transaction-a (:related-to %)))
              relationships))))

(deftest transaction-effects-fixture-pins-its-notebook-and-render-receipt
  (let [fixture-path (.resolve runner/repo-root
                               "data/reference-fixtures/transaction-effects-v1.edn")
        fixture (edn/read-string (slurp (.toFile fixture-path)))
        artifacts (get-in fixture [:presentation :artifacts])
        notebook (some #(when (= :transaction-effects-notebook (:artifact/id %)) %)
                       artifacts)
        render (some #(when (= :transaction-effects-notebook-render (:artifact/id %)) %)
                     artifacts)
        notebook-path (.resolve runner/repo-root (:path notebook))
        render-path (.resolve runner/repo-root (:path render))
        receipt (edn/read-string (slurp (.toFile render-path)))
        reservation (some #(when (= :protected-capital-reservation-fixture
                                   (:artifact/id %)) %)
                          artifacts)
        reservation-fixture-path (.resolve runner/repo-root (:path reservation))
        reservation-fixture (edn/read-string (slurp (.toFile reservation-fixture-path)))
        progression-render (some #(when (= :protected-capital-reservation-progression-render
                                           (:artifact/id %)) %)
                                 artifacts)
        progression-render-path (.resolve runner/repo-root (:path progression-render))
        progression-receipt (edn/read-string (slurp (.toFile progression-render-path)))]
    (is (every? (fn [{:keys [path sha256]}]
                  (= sha256 (sha256-file (.resolve runner/repo-root path))))
                artifacts))
    (is (= (:sha256 notebook) (sha256-file notebook-path)))
    (is (= (:sha256 render) (sha256-file render-path)))
    (is (= (:sha256 notebook) (:source/notebook-sha256 receipt)))
    (is (= :passed (:evaluation/status receipt)))
    (is (= (:sha256 progression-render) (sha256-file progression-render-path)))
    (is (= (:sha256 (some #(when (= :protected-capital-reservation-progression
                                    (:artifact/id %)) %)
                          artifacts))
           (:source/notebook-sha256 progression-receipt)))
    (is (= :passed (:evaluation/status progression-receipt)))
    (is (= :candidate-adaptation-passed
           (get-in reservation-fixture [:execution :runner-status])))
    (is (= :blocked (get-in reservation-fixture [:execution :upstream-runner-status])))
    (is (false? (get-in reservation-fixture [:execution :proof-admission-exercised?])))
    (is (some #(and (= :demonstrated-by (:relation %))
                    (= :transaction-a (:history/id %))
                    (= :transaction-effects-notebook (:artifact/id %)))
              (:relationships fixture)))
    (is (some #(and (= :complemented-by-separate-local-evm-sequence
                       (:relation %))
                    (= :transaction-effects-notebook (:artifact/id %))
                    (= :protected-capital-reservation-progression (:related-to %)))
              (:relationships fixture)))
    (is (some #(and (= :locally-rendered-as (:relation %))
                    (= :transaction-effects-notebook (:artifact/id %))
                    (= :transaction-effects-notebook-render (:related-to %)))
              (:relationships fixture)))))

(deftest reference-fixture-framework-repositories-match-the-pinned-origin
  (let [repository "https://github.com/protocol-robustness/protocol-robustness-framework.git"
        locations [["data/reference-fixtures/protected-capital-withdrawal-v1.edn"
                    [:source :repository]]
                   ["data/reference-fixtures/manifest-application-v1.edn"
                    [:source :repository]]
                   ["data/reference-fixtures/independent-examination-v1.edn"
                    [:source :repository]]
                   ["data/reference-fixtures/pro-rata-v1.edn"
                    [:related-application-evidence :repository]]
                   ["data/reference-fixtures/protected-capital-reservation-v1.edn"
                    [:source :repository]]
                   ["data/reference-fixtures/transaction-effects-v1.edn"
                    [:source :repository]]
                   ["data/reference-fixtures/cross-application-capability-v1.edn"
                    [:shared-capability :host-repository]]]]
    (doseq [[path repository-path] locations]
      (let [fixture (edn/read-string
                     (slurp (.toFile (.resolve runner/repo-root path))))]
        (is (= repository (get-in fixture repository-path)) path)))))

(deftest linked-fixture-evidence-digests-match-the-declared-checkouts
  (let [catalog (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/pro-rata-v1.edn"))))
        examination (edn/read-string
                     (slurp (.toFile (.resolve runner/repo-root
                                              "data/reference-fixtures/independent-examination-v1.edn"))))
        cross-application (edn/read-string
                           (slurp (.toFile (.resolve runner/repo-root
                                                    "data/reference-fixtures/cross-application-capability-v1.edn"))))
        shared (:shared-capability cross-application)
        sew (nth (:applications cross-application) 2)
        host-repository (get-in runner/config [:prf-host :git/url])
        allocation-repository (get-in runner/config [:packages :allocation :git/url])
        allocation-revision (get-in runner/config [:packages :allocation :git/sha])
        linked-records
        [{:repository allocation-repository
          :revision allocation-revision
          :artifacts (get-in examination [:related-allocation-evidence :artifacts])}
         {:repository host-repository
          :revision (get-in catalog [:related-application-evidence :revision])
          :artifacts (get-in catalog [:related-application-evidence :artifacts])}
         {:repository host-repository
          :revision (get-in catalog [:related-settlement-evidence :revision])
          :artifacts (get-in catalog [:related-settlement-evidence :artifacts])}
         {:repository host-repository
          :revision (:host-revision shared)
          :artifacts (into [{:path (get-in shared [:versioned-api-source :path])
                             :sha256 (get-in shared [:versioned-api-source :sha256])}]
                           (for [{:keys [source-path source-sha256]}
                                 (:applications cross-application)]
                             {:path source-path :sha256 source-sha256}))}
         {:repository (:repository sew)
          :revision (:revision sew)
          :artifacts [{:path (:adapter-path sew) :sha256 (:adapter-sha256 sew)}
                      {:path (:test-path sew) :sha256 (:test-sha256 sew)}]}]]
    (doseq [{:keys [repository revision artifacts]} linked-records
            :let [result (reference-artifact-digest-results repository revision artifacts)]]
      (is (:checkout? result) (str "No checkout for " repository " at " revision))
      (is (:revision-matches? result)
          (str "Checkout HEAD does not match " revision " for " repository))
      (is (:checkout-clean? result)
          (str "Pinned source checkout is dirty for " repository))
      (is (every? :exists? (:artifacts result))
          (pr-str (remove :exists? (:artifacts result))))
      (is (every? :digest-matches? (:artifacts result))
          (pr-str (remove :digest-matches? (:artifacts result)))))))

(deftest pro-rata-catalog-links-amount-only-settlement-evidence
  (let [catalog (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/pro-rata-v1.edn"))))
        evidence (:related-settlement-evidence catalog)
        artifacts (:artifacts evidence)
        artifact-by-id (into {} (map (juxt :artifact/id identity) artifacts))
        host-root (runner/host-path)
        artifact-path (fn [artifact-id]
                        (.resolve host-root (:path (get artifact-by-id artifact-id))))
        transfers (json/read-str (slurp (.toFile (artifact-path
                                                   :partial-fill-beneficiary-transfers)))
                                 :key-fn keyword)
        funding (json/read-str
                 (slurp (.toFile (.resolve host-root
                                          "examples/partial-fill/evidence/v3-live-context/funding-observation.json")))
                 :key-fn keyword)
        terminal (json/read-str (slurp (.toFile (artifact-path
                                                  :partial-fill-terminal-claim-state)))
                                :key-fn keyword)
        allocator-payouts (->> transfers
                               (remove #(= (:reserve funding) (:from %)))
                               (map :amount)
                               sort
                               vec)
        allocation-fixture (edn/read-string
                            (slurp (.toFile (.resolve runner/repo-root
                                                     "data/reference-fixtures/multi-funder-pool-v1.edn"))))
        expected (edn/read-string
                  (slurp (.toFile (.resolve runner/repo-root
                                           "data/reference-fixtures/multi-funder-pool-v1.expected.edn"))))
        expected-allocation-amounts (->> (get-in expected [:expected :allocations])
                                         (map :allocated)
                                         sort
                                         vec)
        tests-entry (get artifact-by-id :partial-fill-claim-conformance-tests)
        test-source (slurp (.toFile (artifact-path :partial-fill-claim-conformance-tests)))]
    (is (= :separate-source-bound-local-evm-run (:scope evidence)))
    (is (= 31337 (:chainId terminal)))
    (is (= "Closed" (:operationState terminal)))
    (is (= 0 (:outstandingLiability terminal)))
    (is (= expected-allocation-amounts allocator-payouts))
    (is (= [14 21 35] allocator-payouts))
    (is (= :notebooks/multi-funder-pool-v1
           (get-in allocation-fixture [:allocator-request :allocation/id])))
    (is (every? (fn [{:keys [path sha256]}]
                  (= sha256 (sha256-file (.resolve host-root path))))
                artifacts))
    (is (= "test_QualificationWithdrawsAndClosesExactly"
           (get-in tests-entry [:tests 0 :function])))
    (is (.contains test-source "function test_QualificationWithdrawsAndClosesExactly()"))
    (is (= "test_RejectOverWithdrawalAndDuplicateConsumption"
           (get-in tests-entry [:tests 1 :function])))
    (is (.contains test-source "function test_RejectOverWithdrawalAndDuplicateConsumption()"))))

(deftest row-identity-splitting-fixture-is-pinned-and-controlled
  (let [catalog (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/pro-rata-v1.edn"))))
        entry (some #(when (= :row-identity-splitting-rounding-001 (:fixture/id %)) %)
                    (:composition-fixtures catalog))
        input-path (.resolve runner/repo-root (:path entry))
        input (edn/read-string (slurp (.toFile input-path)))
        expected-entry (:expectations entry)
        expected-path (.resolve runner/repo-root (:path expected-entry))
        expected (edn/read-string (slurp (.toFile expected-path)))
        baseline-rows (get-in input [:baseline :request :rows])
        split-rows (get-in input [:split-variation :request :rows])]
    (is (= :fx-02-multi-actor-pro-rata (:family/id entry)))
    (is (= :row-identity-splitting-rounding-001 (:fixture/id input)))
    (is (= (:fixture/id input) (:fixture/id expected)))
    (is (= (:sha256 entry) (sha256-file input-path)))
    (is (= (:sha256 expected-entry) (sha256-file expected-path)))
    (is (= 1N (get-in input [:baseline :request :available])))
    (is (= 1N (get-in input [:split-variation :request :available])))
    (is (= 4N (reduce + 0N (map :weight baseline-rows))))
    (is (= 4N (reduce + 0N (map :weight split-rows))))
    (is (= {"Alice" 0N "Bob" 1N}
           (get-in expected [:expected :baseline-beneficiary-totals])))
    (is (= {"Alice" 1N "Bob" 0N}
           (get-in expected [:expected :split-beneficiary-totals])))))

(deftest additional-liquidity-fixture-is-pinned-and-controls-only-pool-size
  (let [catalog (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/pro-rata-v1.edn"))))
        entry (some #(when (= :multi-funder-additional-liquidity-001 (:fixture/id %)) %)
                    (:composition-fixtures catalog))
        input-path (.resolve runner/repo-root (:path entry))
        input (edn/read-string (slurp (.toFile input-path)))
        expected-entry (:expectations entry)
        expected-path (.resolve runner/repo-root (:path expected-entry))
        expected (edn/read-string (slurp (.toFile expected-path)))
        baseline-path (.resolve runner/repo-root
                                "data/reference-fixtures/multi-funder-pool-v1.edn")
        baseline (edn/read-string (slurp (.toFile baseline-path)))]
    (is (= :fx-02-multi-actor-pro-rata (:family/id entry)))
    (is (= :multi-funder-shared-pool-001 (:related-to input)))
    (is (= (:sha256 entry) (sha256-file input-path)))
    (is (= (:sha256 expected-entry) (sha256-file expected-path)))
    (is (= (:fixture/id input) (:fixture/id expected)))
    (is (= (:fixture/id baseline) (:related-to input)))
    (is (= (get-in baseline [:allocator-request :rows])
           (get-in input [:allocator-request :rows])))
    (is (= (:beneficiary-map baseline) (:beneficiary-map input)))
    (is (= (select-keys (:allocator-request baseline)
                        [:rounding-policy :tie-break-policy :redistribution-policy])
           (select-keys (:allocator-request input)
                        [:rounding-policy :tie-break-policy :redistribution-policy])))
    (is (= 90N (reduce + 0N (map :contribution (:funders input)))))
    (is (= 90N (get-in input [:allocator-request :available])))
    (is (= 90N (get-in expected [:expected :allocated-total])))
    (is (= [45N 27N 18N]
           (mapv :allocated (get-in expected [:expected :allocations]))))))

(deftest non-monotonic-liquidity-fixture-is-a-pinned-controlled-variation
  (let [root (.resolve runner/repo-root "data/reference-fixtures")
        catalog (edn/read-string (slurp (.toFile (.resolve root "pro-rata-v1.edn"))))
        entry (some #(when (= :non-monotonic-liquidity-001 (:fixture/id %)) %)
                    (:composition-fixtures catalog))
        input-path (.resolve runner/repo-root (:path entry))
        input (edn/read-string (slurp (.toFile input-path)))
        expectation-entry (:expectations entry)
        expectation-path (.resolve runner/repo-root (:path expectation-entry))
        expectation (edn/read-string (slurp (.toFile expectation-path)))
        baseline (get-in input [:baseline :allocator-request])
        increased (get-in input [:increased-liquidity :allocator-request])
        expected-cases (into {} (map (juxt :case/id identity)
                                     (get-in expectation [:expected :cases])))
        baseline-allocation (into {} (map (juxt :row/id :allocated)
                                          (:allocations (get expected-cases :baseline-four))))
        increased-allocation (into {} (map (juxt :row/id :allocated)
                                           (:allocations (get expected-cases
                                                              :increased-liquidity-five))))]
    (is (= :fx-02-multi-actor-pro-rata (:family/id entry)))
    (is (= (:fixture/id input) (:fixture/id expectation) (:fixture/id entry)))
    (is (= (:sha256 entry) (sha256-file input-path)))
    (is (= (:sha256 expectation-entry) (sha256-file expectation-path)))
    (is (not (contains? input :expected)))
    (is (= (:rows baseline) (:rows increased)))
    (is (= (select-keys baseline [:rounding-policy :tie-break-policy
                                  :redistribution-policy])
           (select-keys increased [:rounding-policy :tie-break-policy
                                   :redistribution-policy])))
    (is (= (:available baseline)
           (reduce + 0N (map :contribution (get-in input [:baseline :funders])))))
    (is (= (:available increased)
           (reduce + 0N (map :contribution (get-in input [:increased-liquidity :funders])))))
    (is (= 1N (- (:available increased) (:available baseline))))
    (is (= 4N (get-in expected-cases [:baseline-four :allocated-total])))
    (is (= 5N (get-in expected-cases [:increased-liquidity-five :allocated-total])))
    (is (= 4N (reduce + 0N (vals baseline-allocation))))
    (is (= 5N (reduce + 0N (vals increased-allocation))))
    (is (= 1N (get baseline-allocation :claim/carol)))
    (is (= 0N (get increased-allocation :claim/carol)))
    (is (= [{:relation :more-liquidity-can-reduce-an-individual-allocation
             :baseline-case :baseline-four
             :variation-case :increased-liquidity-five
             :changes [:available]}]
           (:relationships entry)))))

(deftest forensic-reference-fixture-is-constructed-and-links-existing-evidence
  (let [index (edn/read-string
               (slurp (.toFile (.resolve runner/repo-root
                                        "data/reference-fixtures/index-v1.edn"))))
        fixture (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/incident-forensic-v1.edn"))))
        presentation-artifacts (get-in fixture [:presentation :artifacts])
        notebook-artifact (some #(when (= :incident-investigation-notebook
                                          (:artifact/id %)) %)
                                presentation-artifacts)
        render-artifact (some #(when (= :incident-investigation-render
                                        (:artifact/id %)) %)
                              presentation-artifacts)
        notebook-path (.resolve runner/repo-root (:path notebook-artifact))
        render-path (.resolve runner/repo-root (:path render-artifact))
        render (edn/read-string (slurp (.toFile render-path)))
        indexed-family-ids (set (map :family/id (:families index)))]
    (is (= :constructed (get-in fixture [:case :classification])))
    (is (= :not-received (get-in fixture [:case :allegation :reported-outcome])))
    (is (= :settlement-completed (get-in fixture [:case :operator-report])))
    (is (= #{:fx-04-protected-capital-and-withdrawal
             :fx-05-independent-examination}
           (set (map :family/id (:related-evidence fixture)))))
    (is (every? indexed-family-ids
                (map :family/id (:related-evidence fixture))))
    (is (= 14 (get-in fixture [:expected-investigation :claim-transfer-amount])))
    (is (= 10 (get-in fixture [:expected-investigation :restricted-capital-refund])))
    (is (= (:sha256 notebook-artifact) (sha256-file notebook-path)))
    (is (= (:sha256 render-artifact) (sha256-file render-path)))
    (is (= (:sha256 notebook-artifact) (:source/notebook-sha256 render)))
    (is (= :passed (:evaluation/status render)))
    (is (some #(and (= :presented-by (:relation %))
                    (= :fx-07-incident-based-forensic-examination (:fixture/id %))
                    (= :incident-investigation-notebook (:artifact/id %)))
              (get-in fixture [:presentation :relationships])))))

(deftest protected-capital-reservation-candidate-run-is-source-and-report-bound
  (let [fixture (edn/read-string
                 (slurp (.toFile (.resolve runner/repo-root
                                          "data/reference-fixtures/protected-capital-reservation-v1.edn"))))
        report-path (.resolve runner/repo-root
                              (get-in fixture [:execution :report-path]))
        patch-path (.resolve runner/repo-root
                             (get-in fixture [:execution :adaptation :patch-path]))
        report (json/read-str (slurp (.toFile report-path)) :key-fn keyword)
        failures (filter #(zero? (:status %)) (:transactions report))]
    (is (= :fx-04-protected-capital-and-withdrawal (:family/id fixture)))
    (is (= :blocked (get-in fixture [:execution :upstream-runner-status])))
    (is (= :candidate-adaptation-passed
           (get-in fixture [:execution :runner-status])))
    (is (= (get-in fixture [:execution :report-sha256])
           (sha256-file report-path)))
    (is (= (get-in fixture [:execution :adaptation :patch-sha256])
           (sha256-file patch-path)))
    (is (= (:evm-revision (:source fixture)) (:companion_head report)))
    (is (= 31337 (:chain_id report)))
    (is (empty? (:companion_worktree_status report)))
    (is (= 5 (count failures)))
    (is (= 11 (count (filter #(= 1 (:status %)) (:transactions report)))))
    (is (some #(= "bind ratification authority" (:action %))
              (:transactions report)))
    (is (= [0 1 2] (into [] (keep :revision) (:observed-sequence fixture)))
        "the accepted reservation trace binds the 0 -> 1 -> 2 revision progression")
    (is (= "8afc3ba04f55f140a4e5de29693961d54e044d7cb69051199ecfe295171e58db"
           (get-in fixture [:source :demo-sha256]))
        "the demo script is pinned rather than copied into this repository")
    (let [family (edn/read-string
                  (slurp (.toFile (.resolve runner/repo-root
                                           "data/reference-fixtures/protected-capital-withdrawal-v1.edn"))))]
      (is (some #(and (= :protected-capital-reservation-v1 (:fixture/id %))
                      (= :records-prior-reservation-and-stale-state-protection
                         (:relation %)))
                (:relationships family))))))

(deftest progression-renderer-requires-complete-unique-evidence-projections
  (let [stage {:id :source
               :title "Source"
               :purpose "Commit the inputs."
               :depends-on "A source fixture."
               :inputs "100 requested."
               :source "manifest.json"
               :outcome "Root recorded."
               :checks "Root matches."
               :evidence "qualification.json"
               :status :completed
               :status-reason "Locally reproduced."
               :runtime "Clojure."
               :authority "Fixture only."}
        rendered (progression/render [stage])]
    (is (= :ol (first rendered)))
    (is (= :li (first (nth rendered 2))))
    (is (thrown? clojure.lang.ExceptionInfo
                 (progression/validate-stages! [stage stage])))
    (is (thrown? clojure.lang.ExceptionInfo
                 (progression/validate-stages! [(dissoc stage :evidence)])))
    (is (thrown? clojure.lang.ExceptionInfo
                 (progression/validate-stages! [(assoc stage :status :unknown)])))))

(deftest progression-renderer-keeps-each-authoritative-status-distinct
  (let [statuses [:completed :rejected :blocked :failed :not-executed
                  :not-implemented :not-established]
        stage {:title "Stage" :purpose "Purpose." :depends-on "Input."
               :inputs "Input." :source "source.edn" :outcome "Outcome."
               :checks "Checks." :evidence "evidence.edn"
               :status-reason "Status detail." :runtime "Clojure."
               :authority "Fixture only."}
        rendered (progression/render
                  (mapv (fn [status]
                          (assoc stage :id status :status status))
                        statuses))
        stage-nodes (drop 2 rendered)]
    (is (= statuses (mapv #(keyword (get-in % [1 :data-status])) stage-nodes)))
    (is (= (count statuses)
           (count (set (map #(get-in % [1 :style :border-left]) stage-nodes)))))))

(deftest simulation-renderer-presents-existing-output-with-explicit-scope
  (let [comparison {:order [:alice]
                    :baseline {:rows {:alice {:paid 10}} :liability 10}
                    :alternative {:rows {:alice {:paid 10}} :liability 10}
                    :exact-owner-payment-delta {:alice 0}
                    :liability-delta 0
                    :accounting {:baseline {:valid? true}
                                 :alternative {:valid? true}}}
        projection {:scenario-id :test-shortfall
                    :title "Synthetic comparison"
                    :summary "Existing model output only."
                    :parameters [["Available" 10]]
                    :participants [:alice]
                    :baseline-policy "FCFS"
                    :alternative-policy "Pro-rata"
                    :baseline-order [:alice]
                    :comparisons [comparison]
                    :checks {:accounting true}
                    :counterexamples [{:owner :alice :order [:alice]
                                       :baseline-payment 10 :alternative-payment 10
                                       :delta 0}]
                    :reproduction "run notebook"
                    :limitations ["Synthetic only"]}
        rendered (simulation/render-comparison projection)]
    (is (= :section (first rendered)))
    (is (re-find #"Synthetic comparison" (pr-str rendered)))
    (is (re-find #"Synthetic only" (pr-str rendered)))
    (is (thrown? clojure.lang.ExceptionInfo
                 (simulation/validate-comparison!
                  (assoc projection :checks {:accounting :pass}))))))

(deftest canonical-duplicate-check-groups-by-namespace-across-roots
  (let [first-root (temp-dir)
        second-root (temp-dir)]
    (write-namespace! first-root "prf/canonical/hash.clj")
    (write-namespace! second-root "prf/canonical/hash.clj")
    (is (= 2 (count (get (runner/namespace-inventory
                         [(str first-root) (str second-root)])
                        "prf/canonical/hash.clj"))))
    (is (= 2 (count (get (runner/duplicate-canonical-namespaces
                         [(str first-root) (str second-root)])
                        "prf/canonical/hash.clj"))))
    (is (empty? (runner/duplicate-canonical-namespaces [(str first-root)])))))

(deftest duplicate-notebook-support-sources-must-match
  (let [first-root (temp-dir)
        second-root (temp-dir)
        source-path "resolver_sim/notebook_support/theme.clj"
        source-a "(ns resolver-sim.notebook-support.theme)\n(def color :teal)\n"
        source-b "(ns resolver-sim.notebook-support.theme)\n(def color :blue)\n"
        matching (do (write-source! first-root source-path source-a)
                     (write-source! second-root source-path source-a)
                     (runner/namespace-inventory [(str first-root) (str second-root)]))]
    (is (empty? (runner/conflicting-notebook-source-copies matching)))
    (write-source! second-root source-path source-b)
    (let [divergent (runner/namespace-inventory [(str first-root) (str second-root)])]
      (is (= 2 (count (get divergent source-path))))
      (is (= 2 (count (get (runner/conflicting-notebook-source-copies divergent)
                           source-path)))))))

(deftest canonical-duplicate-check-includes-jars
  (let [source-root (temp-dir)
        jar-path (.resolve (temp-dir) "canonical.jar")]
    (write-namespace! source-root "prf/canonical/hash.clj")
    (write-namespace-jar! jar-path "prf/canonical/hash.clj")
    (is (= 2 (count (get (runner/duplicate-canonical-namespaces
                         [(str source-root) (str jar-path)])
                        "prf/canonical/hash.clj"))))))

(deftest setup-flags-reject-empty-and-unknown-options
  (is (= {:error :missing-options} (runner/setup-options [])))
  (is (= {:error :unknown-options :options #{"--surprise"}}
         (runner/setup-options ["--standalone" "--surprise"])))
    (is (= {:standalone true :prf-host false :packages false
            :external-application false :all false}
         (runner/setup-options ["--standalone"]))))

(deftest external-application-profile-is-opt-in-and-pinned
  (let [flags (runner/parse-flags ["--with-external-application"])
        sdeps (edn/read-string (runner/local-deps-sdeps flags))
        command (runner/build-command :ef-demo-pro-rata-allocation
                                      (assoc flags :resource-root (runner/host-path flags))
                                      (Paths/get "/tmp/notebook-build" (make-array String 0)))
        override (get-in sdeps [:aliases :external-application :override-deps
                                'org.protocol-robustness/prf-core])]
    (is (= {:external-application true} flags))
    (is (= (str (runner/host-deps-path flags)) (:local/root override)))
    (is (= (str (runner/external-application-package-path :protocol-model))
           (get-in sdeps [:deps 'org.protocol-robustness/prf-sew-protocol-model :local/root])))
    (is (= (str (runner/external-application-package-path :pro-rata-economics))
           (get-in sdeps [:deps 'org.protocol-robustness/prf-sew-pro-rata-economics :local/root])))
    (is (= (str (runner/external-application-package-path :pro-rata-slashing))
           (get-in sdeps [:deps 'org.protocol-robustness/prf-sew-pro-rata-slashing :local/root])))
    (is (= (str (runner/external-application-package-path :yield-integration))
           (get-in sdeps [:deps 'org.protocol-robustness/prf-sew-yield-integration :local/root])))
    (is (= (str (runner/external-application-package-path :reference-validation))
           (get-in sdeps [:deps 'org.protocol-robustness/prf-sew-reference-validation :local/root])))
    (is (= (str (runner/external-application-package-path :research-models))
           (get-in sdeps [:deps 'org.protocol-robustness/prf-sew-research-models :local/root])))
    (is (some #{"-M:external-application"} command))
    (is (some #(and (string? %)
                    (str/includes?
                     % "resolver-sim.protocols.sew.pro-rata.economics-extension"))
              command))
    (is (some #(and (string? %)
                    (str/includes?
                     % "resolver-sim.protocols.sew.reference-validation-extension"))
              command))
    (is (some #(and (string? %)
                    (str/includes? % "resolver-sim.protocols.sew.yield-extension"))
              command))
    (is (some #(and (string? %)
                    (str/includes? % "prf.sew.pro-rata-slashing.root="))
              command))
    (is (some #(and (string? %)
                    (str/includes? % "prf.notebooks.root="))
              command))))

(deftest research-lab-homepage-command-uses-pinned-prf-host
  (let [command (runner/build-homepage-command
                 {:prf-host true :resource-root (runner/host-path)}
                 (Paths/get "/tmp/research-lab-build" (make-array String 0)))]
    (is (= "clojure" (first command)))
    (is (some #{"-M"} command))
    (is (some #(and (string? %) (str/includes? % "notebooks/index.clj")) command))))

(deftest host-classpath-excludes-repository-root-and-resolves-local-roots
  (let [host-root (Paths/get "/managed/prf-host/fixture" (make-array String 0))
        source-config {:paths ["." "framework/src" "yield_runtime_src"
                               "pro-rata/contract-source" "framework/resources"]
                       :aliases {:cli {:extra-paths [:paths/protocols-runtime]}
                                 :with-concepts {:extra-deps {}}
                                 :paths/protocols-runtime ["protocols_src"]}
                       :deps {'prf/accounting-reductions
                              {:local/root "framework/packages/accounting-reductions/clj"}}}
        runtime-config (runner/host-dependency-config host-root source-config)]
    (is (= ["framework/src" "yield_runtime_src" "pro-rata/contract-source"
            "framework/resources" "protocols_src"]
           (:paths runtime-config)))
    (is (= "framework/packages/accounting-reductions/clj"
           (get-in runtime-config [:deps 'prf/accounting-reductions :local/root])))))

(deftest host-classpath-composes-pinned-alias-paths-and-dependencies
  (let [host-root (Paths/get "/managed/prf-host/fixture" (make-array String 0))
        source-config {:paths ["." "framework/src" "framework/resources"]
                       :aliases {:cli {:extra-paths [:paths/protocols-runtime]}
                                 :with-concepts {:extra-paths []
                                                 :extra-deps
                                                 {'org.protocol-robustness/prf-concepts
                                                  {:git/url "https://example.invalid/prf-extensions.git"
                                                   :git/sha "0123456789abcdef"
                                                   :deps/root "concepts"}}}
                                 :paths/protocols-runtime ["protocols_src"]}}
        original-config runner/config]
    (with-redefs [runner/config (assoc-in original-config
                                          [:prf-host :classpath-alias]
                                          [:cli :with-concepts])]
      (let [runtime-config (runner/host-dependency-config host-root source-config)]
        (is (= ["framework/src" "framework/resources" "protocols_src"]
               (:paths runtime-config)))
        (is (= {:git/url "https://example.invalid/prf-extensions.git"
                :git/sha "0123456789abcdef"
                :deps/root "concepts"}
               (get-in runtime-config [:deps 'org.protocol-robustness/prf-concepts])))))))

(deftest pinned-source-projection-preserves-only-internal-symlinks
  (let [host-root (temp-dir)
        runtime-root (temp-dir)
        _ (write-source! host-root
                         "yield_runtime_src/resolver_sim/yield/model.clj"
                         "(ns resolver-sim.yield.model)\n")
        _ (Files/createDirectories (.resolve host-root "src/resolver_sim")
                                   (make-array FileAttribute 0))
        link (.resolve host-root "src/resolver_sim/yield")
        projected-link (.resolve runtime-root "src/resolver_sim/yield")
        copier (deref (ns-resolve 'prf.notebooks.runner 'copy-host-source!))]
    (Files/createSymbolicLink link
                              (Paths/get "../../yield_runtime_src/resolver_sim/yield"
                                         (make-array String 0))
                              (make-array FileAttribute 0))
    (copier host-root runtime-root "src" ["src" "yield_runtime_src"])
    (copier host-root runtime-root "yield_runtime_src" ["src" "yield_runtime_src"])
    (is (not (Files/exists projected-link (make-array java.nio.file.LinkOption 0))))
    (is (= "(ns resolver-sim.yield.model)\n"
           (slurp (.toFile (.resolve runtime-root
                                    "yield_runtime_src/resolver_sim/yield/model.clj")))))))

(deftest pinned-source-projection-rejects-external-symlinks
  (let [host-root (temp-dir)
        runtime-root (temp-dir)
        outside-root (temp-dir)
        source (write-source! outside-root "outside.clj" "(ns outside)\n")
        src-root (.resolve host-root "src")
        copier (deref (ns-resolve 'prf.notebooks.runner 'copy-host-source!))]
    (Files/createDirectories src-root (make-array FileAttribute 0))
    (Files/createSymbolicLink (.resolve src-root "outside.clj")
                              source
                              (make-array FileAttribute 0))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo
                          #"symlink escapes"
                          (copier host-root runtime-root "src" ["src"])))))

(deftest missing-registry-paths-are-reported
  (let [registry {:notebooks [{:id :missing :path "notebooks/absent.clj"}]}]
    (is (= [{:notebook/id :missing :notebook/path "notebooks/absent.clj"}]
           (runner/registry-source-errors runner/repo-root registry)))))

(deftest managed-gitlib-paths-are-recorded-portably
  (let [path (str (System/getProperty "user.home")
                  "/.gitlibs/libs/prf/canonical/abc123/clj/src")]
    (is (= "gitlibs:prf/canonical/abc123/clj/src"
           (runner/normalized-classpath-entry path)))))

(deftest relative-classpath-entries-use-the-selected-runtime-root
  (let [base (.resolve runner/cache-root "prf-host/fixture")]
    (is (= "managed:prf-host/fixture/framework/src"
           (runner/normalized-classpath-entry "framework/src" base))))
  (is (= (runner/host-path)
         (runner/runtime-working-directory {:prf-host true}))))
