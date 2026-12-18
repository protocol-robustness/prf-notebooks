^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full
  :nextjournal.clerk/dark-mode true
  :nextjournal.clerk/no-cache true}
(ns notebooks.pro-rata-multi-actor-rounding
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [nextjournal.clerk :as clerk]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.io.scenarios :as scenario-io]
            [resolver-sim.pro-rata-contract.contract :as portable-contract]
            [resolver-sim.protocols.yield :as yield]
            [resolver-sim.scenario.normalize :as normalize]
            [resolver-sim.scenario.runner :as scenario-runner])
  (:import [java.nio.file Files Paths]
           [java.security MessageDigest]))

;; # Multi-Actor Pro-Rata: Shared Liquidity, Caps and Rounding
;;
;; **In plain words:** Combines the portable allocator's test vectors with
;; shared-pool yield scenarios, to show how rounding and caps change when
;; several providers share liquidity. It is an allocation result, not a
;; settlement.
;;
;;
;; This notebook composes existing portable allocator vectors with retained
;; shared-pool yield scenarios. The portable package remains authoritative for
;; rounding and caps; the yield model supplies the multi-provider execution.
;; This is not an independent-funder/obligation settlement or a deployed pool.

(defn- read-edn
  "Read a PRF-owned EDN file: from the classpath in the viewer, or relative to
  the PRF root (the working directory) in the runner."
  [path]
  (edn/read-string (slurp (or (io/resource path) path))))

(defn- read-resource-edn [path]
  (edn/read-string (slurp (io/resource path))))

^{:nextjournal.clerk/no-cache true}
(def fixture-catalog
  (let [catalog (-> "data/reference-fixtures/pro-rata-v1.edn"
                    io/resource
                    slurp
                    edn/read-string)]
    (when-not (and (some #(and (= :multi-funder-shared-pool-001 (:fixture/id %))
                               (get-in % [:expectations :path])
                               (get-in % [:expectations :sha256]))
                         (:composition-fixtures catalog))
                   (seq (get-in catalog [:related-application-evidence :artifacts])))
      (throw (ex-info "Pro-rata reference catalog is missing its composition or application evidence"
                      {:catalog/schema (:catalog/schema catalog)})))
    catalog))

(def multi-funder-reference
  (-> "data/reference-fixtures/multi-funder-pool-v1.edn"
      io/resource
      slurp
      edn/read-string))

(def multi-funder-expectation
  (-> "data/reference-fixtures/multi-funder-pool-v1.expected.edn"
      io/resource
      slurp
      edn/read-string))

(def multi-funder-catalog-entry
  (some #(when (= :multi-funder-shared-pool-001 (:fixture/id %)) %)
        (:composition-fixtures fixture-catalog)))

(defn- host-bytes
  "Read a PRF-owned file. The viewer exposes the host root on the classpath; the
  runner instead sets the working directory to the PRF root."
  [path]
  (if-let [resource (io/resource path)]
    (with-open [input (io/input-stream resource)]
      (.readAllBytes input))
    (Files/readAllBytes (Paths/get path (make-array String 0)))))

(defn- sha256-file [path]
  (let [digest (.digest (MessageDigest/getInstance "SHA-256") (host-bytes path))]
    (apply str (map #(format "%02x" (bit-and 0xff %)) digest))))

(defn- sha256-resource [path]
  (let [bytes (with-open [input (io/input-stream (io/resource path))]
                (.readAllBytes input))
        digest (.digest (MessageDigest/getInstance "SHA-256") bytes)]
    (apply str (map #(format "%02x" (bit-and 0xff %)) digest))))

(def scenario-artifact-checks
  (mapv (fn [{:keys [artifact/id path sha256]}]
          (let [observed (sha256-file path)]
            {:artifact/id id :path path :expected sha256
             :observed observed :matches? (= sha256 observed)}))
        (get-in fixture-catalog [:related-application-evidence :artifacts])))

(def allocation-fixtures
  (mapv (fn [path]
          (let [fixture (read-edn path)
                result (portable-contract/allocate (:request fixture))
                expected-rows (or (get-in fixture [:expected :allocations])
                                 (get-in fixture [:expected :rows]))
                projection (fn [rows]
                             (mapv (juxt :row/id :allocated) rows))]
            {:id (get-in fixture [:request :allocation/id])
             :available (get-in fixture [:request :available])
             :rounding (get-in fixture [:request :rounding-policy])
             :result result
             :expected (:expected fixture)
             :rows-match? (= (projection expected-rows)
                             (projection (:rows result)))
             :total-match? (= (get-in fixture [:expected :allocated-total])
                              (:allocated-total result))
             :residual-match? (= (get-in fixture [:expected :unallocated-residual])
                                 (:unallocated-residual result))}))
        ["pro-rata/portable-contract/vectors/allocation-rounding-001.edn"
         "pro-rata/portable-contract/vectors/floor-residual-001.edn"]))

(defn- replay-scenario [path]
  (let [scenario (-> path scenario-io/load-scenario-file normalize/normalize-scenario)]
    (scenario-runner/run-scenario
     scenario
     {:replay-fn #(replay/replay-yield-scenario yield/protocol %)
      :normalize? false
      :source :pinned-host-scenario})))

(def shared-pool-cases
  (mapv replay-scenario
        ["evaluation/scenarios/edn/Y06_multi-party-pro-rata-shortfall.edn"
         "evaluation/scenarios/edn/Y10_shared-pool-largest-remainder-pro-rata.edn"
         "evaluation/scenarios/edn/Y11_cap-constrained-pro-rata-redistribution.edn"]))

(def multi-funder-result
  (portable-contract/allocate (:allocator-request multi-funder-reference)))
(def multi-funder-expected-rows
  (mapv (juxt :row/id :allocated)
        (get-in multi-funder-expectation [:expected :allocations])))
(def multi-funder-observed-rows
  (mapv (juxt :row/id :allocated) (:rows multi-funder-result)))
(def multi-funder-expected-allocation
  (into {} multi-funder-expected-rows))
(def multi-funder-observed-allocation
  (into {} multi-funder-observed-rows))
(def multi-funder-beneficiaries
  (into {} (map (juxt :row/id :beneficiary))
        (:beneficiary-map multi-funder-reference)))
(def multi-funder-source-hash
  (sha256-resource "data/reference-fixtures/multi-funder-pool-v1.edn"))
(def multi-funder-expectation-hash
  (sha256-resource (get-in multi-funder-catalog-entry [:expectations :path])))

^{:nextjournal.clerk/no-cache true}
(def additional-liquidity-reference
  (read-resource-edn "data/reference-fixtures/additional-liquidity-v1.edn"))
(def additional-liquidity-expectation
  (read-resource-edn "data/reference-fixtures/additional-liquidity-v1.expected.edn"))
(def additional-liquidity-catalog-entry
  (some #(when (= :multi-funder-additional-liquidity-001 (:fixture/id %)) %)
        (:composition-fixtures fixture-catalog)))
(def additional-liquidity-result
  (portable-contract/allocate (:allocator-request additional-liquidity-reference)))
(def additional-liquidity-source-hash
  (sha256-resource "data/reference-fixtures/additional-liquidity-v1.edn"))
(def additional-liquidity-expectation-hash
  (sha256-resource (get-in additional-liquidity-catalog-entry [:expectations :path])))
(def additional-liquidity-expected-allocation
  (into {} (map (juxt :row/id :allocated)
                (get-in additional-liquidity-expectation [:expected :allocations]))))
(def additional-liquidity-observed-allocation
  (into {} (map (juxt :row/id :allocated) (:rows additional-liquidity-result))))

^{:nextjournal.clerk/no-cache true}
(def non-monotonic-liquidity-reference
  (read-resource-edn "data/reference-fixtures/non-monotonic-liquidity-v1.edn"))
(def non-monotonic-liquidity-expectation
  (read-resource-edn "data/reference-fixtures/non-monotonic-liquidity-v1.expected.edn"))
(def non-monotonic-liquidity-catalog-entry
  (some #(when (= :non-monotonic-liquidity-001 (:fixture/id %)) %)
        (:composition-fixtures fixture-catalog)))
(def non-monotonic-baseline-result
  (portable-contract/allocate
   (get-in non-monotonic-liquidity-reference [:baseline :allocator-request])))
(def non-monotonic-increased-result
  (portable-contract/allocate
   (get-in non-monotonic-liquidity-reference [:increased-liquidity :allocator-request])))
^{:nextjournal.clerk/no-cache true}
(def non-monotonic-liquidity-source-hash
  (sha256-resource "data/reference-fixtures/non-monotonic-liquidity-v1.edn"))
^{:nextjournal.clerk/no-cache true}
(def non-monotonic-liquidity-expectation-hash
  (sha256-resource (get-in non-monotonic-liquidity-catalog-entry [:expectations :path])))
(defn- allocation-projection [result]
  (mapv (juxt :row/id :allocated) (:rows result)))
(def non-monotonic-observed-allocations
  {:baseline (allocation-projection non-monotonic-baseline-result)
   :increased-liquidity (allocation-projection non-monotonic-increased-result)})

^{:nextjournal.clerk/no-cache true}
(def fragmented-rounding-reference
  (read-resource-edn "data/reference-fixtures/fragmented-rounding-v1.edn"))

^{:nextjournal.clerk/no-cache true}
(def fragmented-rounding-expectation
  (read-resource-edn "data/reference-fixtures/fragmented-rounding-v1.expected.edn"))
(def fragmented-rounding-catalog-entry
  (some #(when (= :fragmented-funding-rounding-001 (:fixture/id %)) %)
        (:composition-fixtures fixture-catalog)))
(def pooled-rounding-result
  (portable-contract/allocate (:pooled-request fragmented-rounding-reference)))
(def fragmented-rounding-results
  (mapv (fn [{:keys [contribution/id request]}]
          {:contribution/id id :result (portable-contract/allocate request)})
        (:fragmented-requests fragmented-rounding-reference)))
(def fragmented-beneficiary-totals
  (reduce (fn [totals {:keys [result]}]
            (reduce (fn [totals {:keys [row/id allocated]}]
                      (update totals id (fnil + 0N) allocated))
                    totals (:rows result)))
          {} fragmented-rounding-results))
(def fragmented-allocation-roots
  (into [(:allocation/hash pooled-rounding-result)]
        (map (comp :allocation/hash :result) fragmented-rounding-results)))
(def fragmented-rounding-source-hash
  (sha256-resource "data/reference-fixtures/fragmented-rounding-v1.edn"))
(def fragmented-rounding-expectation-hash
  (sha256-resource "data/reference-fixtures/fragmented-rounding-v1.expected.edn"))

^{:nextjournal.clerk/no-cache true}
(def row-identity-splitting-reference
  (read-resource-edn "data/reference-fixtures/row-identity-splitting-v1.edn"))

^{:nextjournal.clerk/no-cache true}
(def row-identity-splitting-expectation
  (read-resource-edn "data/reference-fixtures/row-identity-splitting-v1.expected.edn"))
^{:nextjournal.clerk/no-cache true}
(def row-identity-splitting-catalog-entry
  (some #(when (= :row-identity-splitting-rounding-001 (:fixture/id %)) %)
        (:composition-fixtures fixture-catalog)))
(def row-identity-baseline-result
  (portable-contract/allocate (get-in row-identity-splitting-reference [:baseline :request])))
(def row-identity-split-result
  (portable-contract/allocate (get-in row-identity-splitting-reference [:split-variation :request])))
(defn- beneficiary-totals [result beneficiary-map]
  (let [beneficiaries (into {} (map (juxt :row/id :beneficiary) beneficiary-map))]
    (reduce (fn [totals {:keys [row/id allocated]}]
              (update totals (get beneficiaries id) (fnil + 0N) allocated))
            {} (:rows result))))
(def row-identity-baseline-beneficiary-totals
  (beneficiary-totals row-identity-baseline-result
                      (get-in row-identity-splitting-reference [:baseline :beneficiary-map])))
(def row-identity-split-beneficiary-totals
  (beneficiary-totals row-identity-split-result
                      (get-in row-identity-splitting-reference [:split-variation :beneficiary-map])))
^{:nextjournal.clerk/no-cache true}
(def row-identity-splitting-source-hash
  (sha256-resource "data/reference-fixtures/row-identity-splitting-v1.edn"))
^{:nextjournal.clerk/no-cache true}
(def row-identity-splitting-expectation-hash
  (sha256-resource "data/reference-fixtures/row-identity-splitting-v1.expected.edn"))

(defn- observed-metric [entry name]
  (get-in entry [:replay-result :metrics (keyword name)]))

(defn- scenario-allocation-event [scenario]
  (some (fn [{:keys [action] :as event}]
          (when (= "yield_withdraw_shared"
                   (if (keyword? action) (name action) action))
            event))
        (:events scenario)))

(defn- provider-input-rows [{:keys [scenario]}]
  (let [allocation-event (scenario-allocation-event scenario)
        caps (get-in allocation-event [:params :effective-caps])]
    (for [{:keys [action params]} (:events scenario)
          :when (= "yield_deposit" (if (keyword? action) (name action) action))
          :let [owner (:owner-id params)]]
      [(:scenario-id scenario) owner (:amount params) (get caps owner)])))

(def checks
  {:portable-vector-projections
   (every? #(and (:rows-match? %) (:total-match? %) (:residual-match? %))
           allocation-fixtures)
   :shared-pool-scenario-expectations
   (every? :pass? shared-pool-cases)
   :multi-funder-total-matches-allocator-input
   (= (reduce + 0 (map :contribution (:funders multi-funder-reference)))
      (get-in multi-funder-reference [:allocator-request :available]))
   :multi-funder-source-hash-matches-catalog
   (= (:sha256 multi-funder-catalog-entry) multi-funder-source-hash)
   :multi-funder-expectation-is-separate-and-pinned
   (and (= (:fixture/id multi-funder-reference)
           (:fixture/id multi-funder-expectation))
        (= (get-in multi-funder-catalog-entry [:expectations :sha256])
           multi-funder-expectation-hash))
   :multi-funder-allocation-rows-match
   (= multi-funder-expected-allocation multi-funder-observed-allocation)
   :multi-funder-allocated-total-matches
   (= (get-in multi-funder-expectation [:expected :allocated-total])
      (:allocated-total multi-funder-result))
   :multi-funder-residual-matches
   (= (get-in multi-funder-expectation [:expected :unallocated-residual])
      (:unallocated-residual multi-funder-result))
   :additional-liquidity-input-and-expectation-are-pinned
   (and (= (:fixture/id additional-liquidity-reference)
           (:fixture/id additional-liquidity-expectation))
        (= (:sha256 additional-liquidity-catalog-entry)
           additional-liquidity-source-hash)
        (= (get-in additional-liquidity-catalog-entry [:expectations :sha256])
           additional-liquidity-expectation-hash))
   :additional-liquidity-is-a-controlled-baseline-variation
   (and (= (:fixture/id multi-funder-reference)
           (:related-to additional-liquidity-reference))
        (= (get-in multi-funder-reference [:allocator-request :rows])
           (get-in additional-liquidity-reference [:allocator-request :rows]))
        (= (:beneficiary-map multi-funder-reference)
           (:beneficiary-map additional-liquidity-reference))
        (= (select-keys (:allocator-request multi-funder-reference)
                        [:rounding-policy :tie-break-policy :redistribution-policy])
           (select-keys (:allocator-request additional-liquidity-reference)
                        [:rounding-policy :tie-break-policy :redistribution-policy])))
   :additional-liquidity-funding-and-allocation-match
   (and (= 90N (reduce + 0N (map :contribution (:funders additional-liquidity-reference))))
        (= (get-in additional-liquidity-reference [:allocator-request :available])
           (get-in additional-liquidity-expectation [:expected :contribution-total]))
        (= additional-liquidity-expected-allocation additional-liquidity-observed-allocation)
        (= (get-in additional-liquidity-expectation [:expected :allocated-total])
           (:allocated-total additional-liquidity-result))
        (= (get-in additional-liquidity-expectation [:expected :unallocated-residual])
           (:unallocated-residual additional-liquidity-result)))
   :additional-liquidity-preserves-proportional-allocation
   (let [baseline-amounts (into {} (map (juxt :row/id :allocated)
                                        (:rows multi-funder-result)))
         baseline-total (get-in multi-funder-reference [:allocator-request :available])
         variation-total (get-in additional-liquidity-reference
                                  [:allocator-request :available])]
     (every? (fn [[row-id amount]]
               (= (* amount baseline-total)
                  (* (get baseline-amounts row-id) variation-total)))
             additional-liquidity-observed-allocation))
   :non-monotonic-liquidity-fixture-and-expectation-are-pinned
   (and (= :non-monotonic-liquidity-001
           (:fixture/id non-monotonic-liquidity-reference)
           (:fixture/id non-monotonic-liquidity-expectation)
           (:fixture/id non-monotonic-liquidity-catalog-entry))
        (= (:sha256 non-monotonic-liquidity-catalog-entry)
           non-monotonic-liquidity-source-hash)
        (= (get-in non-monotonic-liquidity-catalog-entry [:expectations :sha256])
           non-monotonic-liquidity-expectation-hash))
   :non-monotonic-liquidity-changes-only-available-pool
   (let [baseline (get-in non-monotonic-liquidity-reference [:baseline :allocator-request])
         increased (get-in non-monotonic-liquidity-reference
                           [:increased-liquidity :allocator-request])]
     (and (= (:rows baseline) (:rows increased))
          (= (select-keys baseline [:rounding-policy :tie-break-policy
                                    :redistribution-policy])
             (select-keys increased [:rounding-policy :tie-break-policy
                                     :redistribution-policy]))
          (= (:available baseline)
             (reduce + 0N (map :contribution
                               (get-in non-monotonic-liquidity-reference
                                       [:baseline :funders]))))
          (= (:available increased)
             (reduce + 0N (map :contribution
                               (get-in non-monotonic-liquidity-reference
                                       [:increased-liquidity :funders]))))
          (< (:available baseline) (:available increased))))
   :non-monotonic-liquidity-matches-pinned-allocation-amounts
   (let [expected-cases (into {} (map (juxt :case/id identity)
                                     (get-in non-monotonic-liquidity-expectation
                                             [:expected :cases])))]
     (and (= (into {} (map (juxt :row/id :allocated)
                           (:allocations (get expected-cases :baseline-four))))
             (into {} (:baseline non-monotonic-observed-allocations)))
          (= (into {} (map (juxt :row/id :allocated)
                           (:allocations (get expected-cases :increased-liquidity-five))))
             (into {} (:increased-liquidity non-monotonic-observed-allocations)))
          (= 4N (:allocated-total non-monotonic-baseline-result))
          (= 5N (:allocated-total non-monotonic-increased-result))
          (= 0N (:unallocated-residual non-monotonic-baseline-result))
          (= 0N (:unallocated-residual non-monotonic-increased-result))
          (= 1N (get (into {} (:baseline non-monotonic-observed-allocations))
                     :claim/carol))
          (= 0N (get (into {} (:increased-liquidity non-monotonic-observed-allocations))
                     :claim/carol))))
   :fragmentation-input-and-expectation-are-pinned
   (and (= (:sha256 fragmented-rounding-catalog-entry)
           fragmented-rounding-source-hash)
        (= (get-in fragmented-rounding-catalog-entry [:expectations :sha256])
           fragmented-rounding-expectation-hash)
        (= (:fixture/id fragmented-rounding-reference)
           (:fixture/id fragmented-rounding-expectation)))
   :pooled-rounding-matches-independent-expectation
   (= (mapv (juxt :row/id :allocated)
            (get-in fragmented-rounding-expectation [:expected :pooled-allocations]))
      (mapv (juxt :row/id :allocated) (:rows pooled-rounding-result)))
   :fragmented-rounding-matches-independent-expectation
   (= (into {} (map (juxt :row/id :allocated)
                    (get-in fragmented-rounding-expectation
                            [:expected :fragmented-beneficiary-totals])))
      fragmented-beneficiary-totals)
   :funding-conservation-and-allocation-identity-difference
   (and (= (get-in fragmented-rounding-expectation [:expected :contribution-total])
           (reduce + 0N (map :amount (:contributions fragmented-rounding-reference))))
        (= 4 (count (distinct fragmented-allocation-roots)))
        (= (:allocated-total pooled-rounding-result)
           (reduce + 0N
                   (map :allocated
                        (mapcat :rows (map :result fragmented-rounding-results))))))
   :row-identity-catalog-entry-present
   (some? row-identity-splitting-catalog-entry)
   :row-identity-input-hash-matches
   (= (:sha256 row-identity-splitting-catalog-entry)
      row-identity-splitting-source-hash)
   :row-identity-expectation-hash-matches
   (= (get-in row-identity-splitting-catalog-entry [:expectations :sha256])
      row-identity-splitting-expectation-hash)
   :row-identity-fixture-identities-match
   (= (:fixture/id row-identity-splitting-reference)
      (:fixture/id row-identity-splitting-expectation))
   :row-identity-splitting-preserves-available-and-aggregate-weight
   (let [baseline-request (get-in row-identity-splitting-reference [:baseline :request])
         split-request (get-in row-identity-splitting-reference [:split-variation :request])]
     (and (= (:available baseline-request) (:available split-request))
          (= (reduce + 0N (map :weight (:rows baseline-request)))
             (reduce + 0N (map :weight (:rows split-request)))
             (get-in row-identity-splitting-reference [:shared-policy :total-weight]))))
   :row-identity-splitting-reproduces-pinned-outcomes
   (let [expected (:expected row-identity-splitting-expectation)
         row-map (fn [result]
                   (into {} (map (juxt :row/id :allocated) (:rows result))))]
     (and (= (:baseline-row-allocations expected)
             (row-map row-identity-baseline-result))
          (= (:split-row-allocations expected)
             (row-map row-identity-split-result))
          (= (:baseline-beneficiary-totals expected)
             row-identity-baseline-beneficiary-totals)
          (= (:split-beneficiary-totals expected)
             row-identity-split-beneficiary-totals)
          (= (:baseline-result-root expected)
             (:allocation/hash row-identity-baseline-result))
          (= (:split-result-root expected)
             (:allocation/hash row-identity-split-result))
          (= (:allocated-total expected) (:allocated-total row-identity-baseline-result))
          (= (:allocated-total expected) (:allocated-total row-identity-split-result))
          (not= row-identity-baseline-beneficiary-totals
                row-identity-split-beneficiary-totals)))
   :displayed-scenario-metrics-match-expectations
   (every? (fn [{:keys [scenario] :as entry}]
             (every? (fn [{:keys [name value]}]
                       (= value (observed-metric entry name)))
                     (get-in scenario [:expectations :metrics])))
           shared-pool-cases)
   :pinned-scenario-source-artifacts
   (and (= :fx-02-multi-actor-pro-rata
           (get-in fixture-catalog [:families 0 :family/id]))
        (seq scenario-artifact-checks)
        (every? :matches? scenario-artifact-checks))})

(when-not (every? true? (vals checks))
  (throw (ex-info (str "Multi-actor pro-rata fixture reproduction failed: "
                       (pr-str {:checks checks
                                :catalog-entry multi-funder-catalog-entry
                                :expected-rows multi-funder-expected-rows
                                :observed-rows multi-funder-observed-rows
                                :expected-source-hash (:sha256 multi-funder-catalog-entry)
                                :observed-source-hash multi-funder-source-hash
                                :row-identity-catalog-entry row-identity-splitting-catalog-entry
                                :row-identity-source-hash row-identity-splitting-source-hash
                                :non-monotonic-catalog-entry non-monotonic-liquidity-catalog-entry
                                :non-monotonic-source-hash non-monotonic-liquidity-source-hash
                                :non-monotonic-observed-allocations non-monotonic-observed-allocations
                                :row-identity-expectation-hash row-identity-splitting-expectation-hash
                                :expectation-hash-match?
                                (= (get-in multi-funder-catalog-entry [:expectations :sha256])
                                   multi-funder-expectation-hash)}))
                  {:checks checks
                   :portable-allocation-results (mapv :result allocation-fixtures)
                   :scenario-results (mapv #(select-keys % [:scenario-id :outcome :checks])
                                           shared-pool-cases)})))

(clerk/table
 {:head [:pinned-scenario-artifact :path :sha256-matches]
  :rows (mapv (fn [{:keys [artifact/id path matches?]}]
                [id path matches?])
              scenario-artifact-checks)
  :row-keys [:pinned-scenario-artifact :path :sha256-matches]})

(clerk/html
 [:section
  [:h2 "Two contributions under one illustrative pool policy"]
  [:p "This constructed application fixture declares its own pooling policy, combines two contributions, and passes the resulting available amount to PRF's existing portable allocator. The contribution records are not controller-enforced deposits."]])

(clerk/table
 {:head [:funder :contribution :asset-unit]
  :rows (mapv (fn [{:keys [funder/id contribution]}]
                [id contribution (get-in multi-funder-reference [:asset :identity])])
              (:funders multi-funder-reference))
  :row-keys [:funder :contribution :asset-unit]})

(clerk/table
 {:head [:obligation :beneficiary-label :requested :allocated :matches-fixture]
  :rows (mapv (fn [{:keys [row/id requested allocated]}]
                [id (get multi-funder-beneficiaries id) requested allocated
                 (= allocated (get multi-funder-expected-allocation id))])
              (:rows multi-funder-result))
  :row-keys [:obligation :beneficiary-label :requested :allocated :matches-fixture]})

(clerk/table
 {:head [:pool-input :funders-total :allocator-total :residual :fixture-hashes-match]
  :rows [[(get-in multi-funder-reference [:allocator-request :available])
          (reduce + 0 (map :contribution (:funders multi-funder-reference)))
          (:allocated-total multi-funder-result)
          (:unallocated-residual multi-funder-result)
          (and (= (:sha256 multi-funder-catalog-entry) multi-funder-source-hash)
               (= (get-in multi-funder-catalog-entry [:expectations :sha256])
                  multi-funder-expectation-hash))]]
  :row-keys [:pool-input :funders-total :allocator-total :residual :fixture-hashes-match]})

(clerk/html
 [:section
  [:h2 "Additional liquidity changes amounts while preserving the request policy"]
  [:p "This controlled variation adds one explicitly declared contribution. It keeps the beneficiary rows, beneficiary mapping, weights, rounding, tie-break and redistribution policy fixed, then reruns the same portable allocator with 90 instead of 70 available units. The input and expected output are separate pinned files; the example does not claim the contributions are held in custody."]])

(clerk/table
 {:head [:case :available :funder-total :allocations :residual :result-root]
  :rows [["Shared-pool baseline"
          (get-in multi-funder-reference [:allocator-request :available])
          (reduce + 0N (map :contribution (:funders multi-funder-reference)))
          multi-funder-observed-allocation
          (:unallocated-residual multi-funder-result)
          (:allocation/hash multi-funder-result)]
         ["Additional-liquidity variation"
          (get-in additional-liquidity-reference [:allocator-request :available])
          (reduce + 0N (map :contribution (:funders additional-liquidity-reference)))
          additional-liquidity-observed-allocation
          (:unallocated-residual additional-liquidity-result)
          (:allocation/hash additional-liquidity-result)]]
  :row-keys [:case :available :funder-total :allocations :residual :result-root]})

(clerk/html
 [:section
  [:h2 "More liquidity can reduce an individual allocation"]
  [:p "This controlled largest-remainder pair keeps the three beneficiary rows, weights (5:3:1), requests and tie-break fixed. Increasing the declared pool from four units to five shifts the indivisible remainder: Alice and Bob receive more, while Carol's allocation falls from one unit to zero. Both results conserve the full pool. This is an allocator property of these inputs, not a claim about a deployed funding or settlement path."]])

(let [beneficiaries (into {} (map (juxt :row/id :beneficiary)
                                 (:beneficiary-map non-monotonic-liquidity-reference)))
      baseline (into {} (:baseline non-monotonic-observed-allocations))
      increased (into {} (:increased-liquidity non-monotonic-observed-allocations))]
  (clerk/table
   {:head [:beneficiary :weight :pool-4 :pool-5 :change]
    :rows (mapv (fn [{:keys [row/id weight]}]
                  (let [before (get baseline id 0N)
                        after (get increased id 0N)]
                    [(get beneficiaries id) weight before after (- after before)]))
                (get-in non-monotonic-liquidity-reference
                        [:baseline :allocator-request :rows]))
    :row-keys [:beneficiary :weight :pool-4 :pool-5 :change]}))

(clerk/table
 {:head [:case :available :allocated :residual :prf-host-projection-root :matches]
  :rows [["Four-unit baseline"
          (get-in non-monotonic-liquidity-reference
                  [:baseline :allocator-request :available])
          (:allocated-total non-monotonic-baseline-result)
          (:unallocated-residual non-monotonic-baseline-result)
          (:allocation/hash non-monotonic-baseline-result)
          (:non-monotonic-liquidity-matches-pinned-allocation-amounts checks)]
         ["Five-unit pool"
          (get-in non-monotonic-liquidity-reference
                  [:increased-liquidity :allocator-request :available])
          (:allocated-total non-monotonic-increased-result)
          (:unallocated-residual non-monotonic-increased-result)
          (:allocation/hash non-monotonic-increased-result)
          (:non-monotonic-liquidity-matches-pinned-allocation-amounts checks)]]
  :row-keys [:case :available :allocated :residual :prf-host-projection-root :matches]})

(clerk/html
 [:section
  [:h2 "Pooling versus fragmentation changes indivisible-unit outcomes"]
  [:p "The candidate variation keeps three beneficiaries and one tie-break policy fixed. One pooled three-unit allocation gives one unit to each beneficiary. Three separately identified one-unit allocations each award the indivisible unit to the same canonical first row. The four allocator result roots remain distinct, and the fragmented results conserve all three input units."]])

(clerk/table
 {:head [:allocation-model :beneficiary :allocated :allocation-identities]
  :rows (vec
         (concat
          (map (fn [{:keys [row/id allocated]}]
                 ["Pooled once" id allocated 1])
               (:rows pooled-rounding-result))
          (map (fn [{:keys [row/id]}]
                 ["Three separate requests" id (get fragmented-beneficiary-totals id 0N) 3])
               (:rows pooled-rounding-result))))
  :row-keys [:allocation-model :beneficiary :allocated :allocation-identities]})

(clerk/html
 [:section
  [:h2 "Splitting a beneficiary across rows changes the rounding outcome"]
  [:p "This controlled pair keeps one available unit, total weight four and the rounding policy fixed. The baseline gives Alice and Bob one weight-two row each. The variation keeps Alice unchanged and represents Bob's same total weight with two weight-one rows mapped to Bob. The allocator's canonical row-level tie-break changes the beneficiary totals. Row identity and granularity are therefore economic inputs; this comparison does not authorize rewriting obligations or beneficiary identities."]])

(clerk/table
 {:head [:allocation-case :row-allocations :Alice-total :Bob-total :allocated-total :result-root]
  :rows [["One row per beneficiary"
          (mapv (juxt :row/id :allocated) (:rows row-identity-baseline-result))
          (get row-identity-baseline-beneficiary-totals "Alice")
          (get row-identity-baseline-beneficiary-totals "Bob")
          (:allocated-total row-identity-baseline-result)
          (:allocation/hash row-identity-baseline-result)]
         ["Bob represented by two rows"
          (mapv (juxt :row/id :allocated) (:rows row-identity-split-result))
          (get row-identity-split-beneficiary-totals "Alice")
          (get row-identity-split-beneficiary-totals "Bob")
          (:allocated-total row-identity-split-result)
          (:allocation/hash row-identity-split-result)]]
  :row-keys [:allocation-case :row-allocations :Alice-total :Bob-total :allocated-total :result-root]})

(clerk/table
 {:head [:portable-fixture :available :rounding :row-allocations :total :residual :matches]
  :rows (mapv (fn [{:keys [id available rounding result rows-match? total-match? residual-match?]}]
                [id available rounding
                 (mapv (fn [{:keys [row/id allocated]}] [id allocated]) (:rows result))
                 (:allocated-total result) (:unallocated-residual result)
                 (and rows-match? total-match? residual-match?)])
              allocation-fixtures)
  :row-keys [:portable-fixture :available :rounding :row-allocations :total :residual :matches]})

(clerk/table
 {:head [:shared-pool-scenario :provider-position :deposited-principal :configured-cap]
  :rows (vec (mapcat provider-input-rows shared-pool-cases))
  :row-keys [:shared-pool-scenario :provider-position :deposited-principal :configured-cap]})

(clerk/table
 {:head [:scenario :outcome :passed :expectation-check :replay-steps]
  :rows (mapv (fn [{:keys [scenario pass? outcome steps checks]}]
                [(:scenario-id scenario) outcome pass?
                 (get-in checks [:expectations :ok?]) steps])
              shared-pool-cases)
  :row-keys [:scenario :outcome :passed :expectation-check :replay-steps]})

(clerk/table
 {:head [:scenario :expected-metric :expected :observed :matches]
  :rows (vec
         (mapcat (fn [{:keys [scenario] :as entry}]
                   (map (fn [{:keys [name value]}]
                          [(:scenario-id scenario) name value
                           (observed-metric entry name)
                           (= value (observed-metric entry name))])
                        (get-in scenario [:expectations :metrics])))
                 shared-pool-cases))
  :row-keys [:scenario :expected-metric :expected :observed :matches]})

(clerk/html
 [:section
  [:h2 "How the cases relate"]
  [:p "The two portable vectors isolate arithmetic behavior. With five indivisible units and equal rows, largest remainder awards the tie-break unit to the canonical first row; floor rounding leaves one unit explicitly unallocated. These results are executed by the pinned portable allocation contract, not reimplemented here."]
  [:p "Y06, Y10 and Y11 are existing multi-provider shared-liquidity scenarios. Y06 varies two provider positions under a liquidity shortfall; Y10 uses three equal provider positions; Y11 varies position sizes and applies per-provider caps before redistribution. The notebook runs the pinned scenario files through PRF's yield replay and displays each declared metric beside the observed value."]
  [:p "The two-contribution composition is a separate, constructed learning case. It demonstrates that 40 + 30 supplies 70 units to the portable allocator, which returns 35, 21 and 14 for the three labeled obligations. The allocator computes only from the declared request; this notebook does not claim those contributions were deposited, custody-verified, or settled by an implementation."]
  [:h2 "Scope boundary"]
  [:p "The yield scenarios treat providers as positions in a shared pool. The multi-funder composition, additional-liquidity and non-monotonic rounding cases, fragmentation comparison and row-identity variation are arithmetic projections. They do not prove funding ownership, authorization, actual fragmented settlement funding, or deployment-scoped claim identity. The identity counts refer to allocator results, not a canonical combined settlement root."]
  [:p "All results are local deterministic model replays. They do not establish token transfers or public-chain settlement."]])
