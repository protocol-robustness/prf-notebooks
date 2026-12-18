^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full
  :nextjournal.clerk/dark-mode true}
(ns notebooks.withdrawal-observatory
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.visual.components :as ui]
            [prf.notebooks.visual.comparison :as comparison]
            [prf.notebooks.visual.cytoscape :as cytoscape]
            [prf.notebooks.visual.echarts :as charts]
            [prf.notebooks.visual.evidence :as evidence]
            [prf.notebooks.visual.progression :as progression]
            [prf.notebooks.visual.theme :as theme]
            [resolver-sim.research.withdrawal :as withdrawal]))

;; # Protected Withdrawal
;;
;; **In plain words:** Compares retained outputs from the withdrawal research
;; model with a separate local EVM reservation sequence, which shows custody
;; and rejected transitions. The two parts are distinct; the second is not the
;; model's allocations.
;;
;; This observatory compares retained outputs from the deterministic
;; withdrawal research model. Its local EVM reservation progression is a
;; separate candidate reference: it illustrates custody and rejected
;; transitions, not the model's participant allocations.

(def case-input withdrawal/reference-case)
(def order-results (withdrawal/all-orders case-input))
(def baseline-order (mapv :owner (:claims case-input)))
(def baseline-result (some #(when (= baseline-order (:order %)) %) order-results))
(def protected-result (withdrawal/protected-allocation case-input))
(def participants (mapv :owner (:claims case-input)))
(defn- paid [allocation owner] (get-in allocation [:rows owner :paid]))
(defn- owner-payments [allocation]
  (into {} (map (fn [owner] [owner (paid allocation owner)]) participants)))

(def baseline-payments (owner-payments (:baseline baseline-result)))
(def protected-payments (owner-payments protected-result))
(def comparison-projection
  {:title "Compare withdrawal mechanisms"
   :baseline-identity "First come, first served"
   :candidate-identity "Protected pro-rata"
   :scope "Same three requests, 70 available units, declared baseline order"
   :unit "synthetic units"
   :participants participants
   :baseline baseline-payments
   :candidate protected-payments
   :differences (:exact-owner-payment-delta baseline-result)
   :comparable? true
   :policies {:baseline "Claims paid in supplied order until available cash is exhausted"
              :candidate "Protected pro-rata using the same request set and available cash"}
   :invariants {:baseline-accounting (get-in baseline-result [:accounting :baseline :valid?])
                :candidate-accounting (get-in baseline-result [:accounting :protected :valid?])
                :liability-conservation (= (:available case-input)
                                           (get-in baseline-result [:baseline :liability]))}
   :first-divergence (some (fn [owner]
                             (when-not (zero? (get-in baseline-result
                                                      [:exact-owner-payment-delta owner]))
                               {:participant owner
                                :baseline (get baseline-payments owner)
                                :candidate (get protected-payments owner)
                                :difference (get-in baseline-result
                                                    [:exact-owner-payment-delta owner])}))
                           participants)
   :evidence [{:label "Withdrawal-order model and retained comparison results"
               :href "/notebooks/withdrawal_policy_comparison"
               :status :observed
               :identity "resolver-sim.research.withdrawal/all-orders"}]})

(def capital-flow
  {:unit "synthetic units"
   :nodes [{:id :gross :label "Gross assets · 80" :kind :source :asset :synthetic-usd}
           {:id :available :label "Available · 70" :kind :source :asset :synthetic-usd}
           {:id :restricted :label "Restricted · 10" :kind :restricted :asset :synthetic-usd}
           {:id :alice :label "Alice" :kind :participant :asset :synthetic-usd}
           {:id :bob :label "Bob" :kind :participant :asset :synthetic-usd}
           {:id :carol :label "Carol" :kind :participant :asset :synthetic-usd}]
   :links (vec
           (concat
            [{:source :gross :target :available :amount (:available case-input)
              :classification :allocatable-capital :asset :synthetic-usd
              :policy "Reference case capital classification" :operation "opening statement"
              :evidence "resolver-sim.research.withdrawal/reference-case"}
             {:source :gross :target :restricted :amount (:restricted case-input)
              :classification :restricted-capital :asset :synthetic-usd
              :policy "Reference case capital classification" :operation "opening statement"
              :evidence "resolver-sim.research.withdrawal/reference-case"}]
            (map (fn [owner]
                   {:source :available :target owner
                    :amount (get protected-payments owner)
                    :classification :model-allocated-payment :asset :synthetic-usd
                    :policy "Protected pro-rata" :operation "protected-allocation model result"
                    :evidence "resolver-sim.research.withdrawal/protected-allocation"})
                 participants)))})

(def reservation-fixture
  (edn/read-string (slurp (io/resource
                           "data/reference-fixtures/protected-capital-reservation-v1.edn"))))
(def reservation-report
  (with-open [reader (io/reader (io/resource
                                 "data/reference-fixtures/protected-capital-reservation-local-run-v1.json"))]
    (json/read reader :key-fn keyword)))
(def observed-states (into {} (map (juxt :action identity) (:states reservation-report))))
(def observed-transactions (into {} (map (juxt :action identity) (:transactions reservation-report))))
(def reservation-invariant-checks
  (mapv (fn [[invariant passed?]]
          {:label (-> invariant name (str/replace #"[-?]" " ") str/capitalize)
           :status (if passed? :pass :fail)
           :detail "Recorded invariant result in protected-capital-reservation-v1.edn"})
        (:invariants reservation-fixture)))
(defn- reservation-snapshot [state]
  (when state
    (into {} (map (fn [metric]
                    [metric {:value (get state metric)
                             :unit (if (= :revision metric) "" "synthetic units")}])
                  [:gross :protected :reserved :available :revision]))))

(def reservation-progression
  {:selected-step 0
   :steps
   (mapv (fn [index {:keys [action result error gross protected reserved available revision]}]
           (let [observed-state (or (get observed-states action)
                                    (when (= "Attempt to reserve protected capital" action)
                                      (get observed-states "Baseline: deposit 100; protect 10")))
                 previous-state (or (some (fn [{prior-action :action}]
                                           (get observed-states prior-action))
                                         (reverse (subvec (vec (:observed-sequence reservation-fixture))
                                                          0 index)))
                                    (when (pos? index)
                                      (get observed-states "Baseline: deposit 100; protect 10")))
                 matching-transaction
                 (some (fn [[tx-action tx]]
                         (when (= (str/lower-case action) (str/lower-case tx-action)) tx))
                       observed-transactions)
                 rejected? (= :rejected result)]
             {:id (keyword (str "reservation-step-" revision "-" (hash action)))
              :title action
              :status (if rejected? :rejected :completed)
              :status-reason (when rejected?
                               (str "Retained local transaction status: "
                                    (:status matching-transaction)
                                    "; expected revert: " error))
              :metrics (if rejected?
                         {}
                         {:gross {:value gross :unit "synthetic units"}
                          :protected {:value protected :unit "synthetic units"}
                          :reserved {:value reserved :unit "synthetic units"}
                          :available {:value available :unit "synthetic units"}
                          :revision {:value revision :unit ""}})
              :before (reservation-snapshot previous-state)
              :after (reservation-snapshot (if rejected? previous-state observed-state))
              :operation action :actor "Not recorded"
              :policy "Protected capital floor and reservation revision checks"
              :checks reservation-invariant-checks
              :evidence [{:label "protected-capital-reservation-local-run-v1.json"
                          :status :observed}]
              :failure (when rejected? (str "Expected rejection: " error))
              :recovery (when rejected?
                          "The rejected operation has no retained intermediate state; the next recorded state is shown as its own step.")}))
         (range) (:observed-sequence reservation-fixture))})

(def adversarial-cases
  (vec (for [comparison order-results
             owner participants
             :let [payment (paid (:baseline comparison) owner)
                   reference-payment (get baseline-payments owner)]]
         {:case-id (str (str/join "-" (map name (:order comparison))) "/" (name owner))
          :x (str/join " → " (map name (:order comparison)))
          :y (name owner)
          :value payment
          :counterexample (when (< payment reference-payment)
                            (str "Payment reduced from " reference-payment " to " payment
                                 " when claim order changed"))
          :evidence "model output: all six claim-order permutations"})))
(def adversarial-target-outcomes
  (mapv (fn [owner]
          (let [worst-order (apply min-key #(paid (:baseline %) owner) order-results)
                worst-payment (paid (:baseline worst-order) owner)
                protected-payment (paid protected-result owner)]
            {:target (str/capitalize (name owner))
             :selected-order (str/join " → " (map name (:order worst-order)))
             :worst-case-payment worst-payment
             :protected-payment protected-payment
             :difference-vs-pro-rata (- protected-payment worst-payment)}))
        participants))
(def adversarial-projection
  {:title "How claim order changes participant recovery"
   :x-label "Claim order" :y-label "Participant"
   :cases adversarial-cases
   :search-scope "All six permutations of the three retained claims; deterministic enumeration"
   :decision-model
   {:decision-maker "Hypothetical actor who can choose the FCFS claim order"
    :objective "Minimize one selected claimant's payment"
    :available-actions "All six permutations of Alice, Bob and Carol's claims"
    :selection-rule "For each target independently, select the order with the lowest FCFS payment"
    :limitations "No actor payoff, attack cost, queue authority, mempool timing, coalition behavior or transfer race is modeled. This is an exhaustive ordering stress test, not an executing strategic agent."}
   :targeted-outcomes adversarial-target-outcomes
   :assumptions ["Request amounts and available liquidity remain fixed."
                 "Only FCFS claim order varies; the protected allocation is recomputed for each order."
                 "The worst-case row is selected separately for each target; the rows are not one joint attack."]
   :seeds []
   :counterexamples (->> adversarial-cases
                        (filter :counterexample)
                        (mapv #(select-keys % [:case-id :counterexample :evidence])) )})

(def manifest-reference
  (edn/read-string (slurp (io/resource
                           "data/reference-fixtures/manifest-application-v1.edn"))))
(defn fixture-relationship-graph
  "Adapt retained fixture relationship records without changing their meaning."
  [fixture]
  (let [relationships (:relationships fixture)
        endpoints (distinct
                   (mapcat (fn [relationship]
                             [(or (:fixture/id relationship) (:artifact/id relationship))
                              (or (and (:fixture/id relationship) (:artifact/id relationship))
                                  (:related-to relationship))])
                           relationships))
        endpoint-label (fn [id] (-> id name (str/replace #"[-_]" " ")))]
    {:nodes (mapv (fn [id]
                    {:id id :label (endpoint-label id)
                     :type (if (some #(= id (:fixture/id %)) relationships)
                             :fixture-reference :artifact)
                     :identity (name id)
                     :definition "Identity recorded by the retained fixture; this relationship does not imply execution or verification."
                     :status :declared :evidence (name (:fixture/id fixture))
                     :evidence-href "/notebooks/manifest_to_outcome"})
                  endpoints)
     :edges (mapv (fn [index relationship]
                    (let [source (or (:fixture/id relationship) (:artifact/id relationship))
                          target (or (and (:fixture/id relationship) (:artifact/id relationship))
                                     (:related-to relationship))]
                      {:id (keyword (str "fixture-relation-" index))
                       :source source :target target
                       :relation (name (:relation relationship))
                       :status :declared :evidence (name (:fixture/id fixture))
                       :evidence-href "/notebooks/manifest_to_outcome"}))
                  (range) relationships)}))

(def manifest-graph (fixture-relationship-graph manifest-reference))

(def model-evidence-graph
  {:nodes [{:id :reference-case :label "Retained withdrawal case" :type :input
            :identity "resolver-sim.research.withdrawal/reference-case"
            :definition "Synthetic input with 100 total requests, 70 available and 10 restricted units."
            :status :observed :evidence "resolver-sim.research.withdrawal/reference-case"
            :evidence-href "/notebooks/withdrawal_policy_comparison"}
           {:id :baseline-output :label "FCFS model output" :type :model-output
            :identity "resolver-sim.research.withdrawal/all-orders · Alice → Bob → Carol"
            :definition (pr-str baseline-payments)
            :status :observed :evidence "resolver-sim.research.withdrawal/all-orders"
            :evidence-href "/notebooks/withdrawal_policy_comparison"}
           {:id :protected-output :label "Protected pro-rata output" :type :model-output
            :identity "resolver-sim.research.withdrawal/protected-allocation"
            :definition (pr-str protected-payments)
            :status :observed :evidence "resolver-sim.research.withdrawal/protected-allocation"
            :evidence-href "/notebooks/withdrawal_policy_comparison"}
           {:id :comparison-output :label "Comparison result" :type :comparison
            :identity "exact-owner-payment-delta"
            :definition (pr-str (:exact-owner-payment-delta baseline-result))
            :status :observed :evidence "resolver-sim.research.withdrawal/all-orders"
            :evidence-href "/notebooks/withdrawal_policy_comparison"}]
   :edges [{:id :case-to-baseline :source :reference-case :target :baseline-output
            :relation "input to FCFS model" :status :observed
            :evidence "resolver-sim.research.withdrawal/all-orders"
            :evidence-href "/notebooks/withdrawal_policy_comparison"}
           {:id :case-to-protected :source :reference-case :target :protected-output
            :relation "input to protected pro-rata model" :status :observed
            :evidence "resolver-sim.research.withdrawal/protected-allocation"
            :evidence-href "/notebooks/withdrawal_policy_comparison"}
           {:id :outputs-to-comparison :source :baseline-output :target :comparison-output
            :relation "compared by exact owner payment delta" :status :observed
            :evidence "resolver-sim.research.withdrawal/all-orders"
            :evidence-href "/notebooks/withdrawal_policy_comparison"}
           {:id :candidate-in-comparison :source :protected-output :target :comparison-output
            :relation "compared by exact owner payment delta" :status :observed
            :evidence "resolver-sim.research.withdrawal/all-orders"
            :evidence-href "/notebooks/withdrawal_policy_comparison"}]})

(def exact-capital-rows
  [{:position "Gross synthetic assets" :amount (:gross case-input) :classification "Opening case"}
   {:position "Available for model allocation" :amount (:available case-input) :classification "Allocatable"}
   {:position "Restricted cash" :amount (:restricted case-input) :classification "Restricted"}])

(clerk/html
 (theme/frame
  :auto
  [:div
   (ui/application-header
    {:eyebrow "PRF research observatory · liquidity and allocation"
     :title "Protected Withdrawal"
     :summary "What happens when participants request more than available capital? Compare mechanisms, follow a retained reservation progression, and inspect the model's bounded order counterexamples."
     :status "Synthetic model · candidate local EVM reference"})
   [:div.prf-grid.prf-grid-4 {:style {:margin-top "18px"}}
    (ui/metric-card {:label "Gross assets" :value (:gross case-input) :unit "units" :detail "Synthetic reference case"})
    (ui/metric-card {:label "Available" :value (:available case-input) :unit "units" :detail "Eligible for allocation"})
    (ui/metric-card {:label "Restricted" :value (:restricted case-input) :unit "units" :detail "Excluded from allocation"})
    (ui/metric-card {:label "Total requests" :value (reduce + (map :requested (:claims case-input))) :unit "units" :detail "Alice 50 · Bob 30 · Carol 20"})]
   (ui/tabs
    [{:id :overview :label "Overview"
      :content
      [:section.prf-grid.prf-grid-2
       [:section.prf-card
        [:h2 "Where does the capital go?"]
        [:p.prf-caption "Protected pro-rata model output. Selecting a flow shows exact amount, classification, policy, operation and evidence reference."]
        (charts/economic-flow capital-flow)
        [:p.prf-note "The 10 units are restricted cash, not a recorded refund. Participant amounts are model allocations, not settled or realised payments; this retained run does not contain withdrawal settlement evidence."]
        (ui/data-table {:columns [{:id :position :label "Capital position"}
                                  {:id :amount :label "Exact amount"}
                                  {:id :classification :label "Classification"}]
                        :rows exact-capital-rows})]
       [:section.prf-card
        [:h2 "Participant roles and governing policies"]
        [:p "Alice, Bob and Carol are synthetic claimants in the retained reference case. Their requests are 50, 30 and 20 units respectively."]
        (ui/policy-panel {:title "Compared mechanisms"
                          :assumptions ["FCFS uses the declared order Alice → Bob → Carol."
                                        "Protected pro-rata uses the same claims and 70 available units."
                                        "The model calculates outcomes; this viewer only formats retained model results."]})
        (ui/evidence-drawer {:title "Reference and reproducibility"
                             :artifacts [{:label "Withdrawal policy comparison notebook"
                                          :href "/notebooks/withdrawal_policy_comparison"
                                          :status :observed
                                          :identity "all-orders model output"}
                                         {:label "Pinned framework revision"
                                          :status :observed
                                          :identity "1b78c9a1d18be920539a40eb10130a3428a66376"}]})]]}
     {:id :progression :label "Progression"
      :content [:section.prf-card
                [:h2 "Explore local reservation progression"]
                [:p.prf-note "This is a separate candidate local-EVM reservation sequence. Rejected operations are retained as rejected steps; their missing intermediate states are not interpolated. Proof admission was not exercised."]
                (progression/progression reservation-progression)]}
     {:id :compare :label "Compare"
      :content (comparison/outcome-comparison comparison-projection)}
     {:id :adversarial :label "Adversarial"
      :content (comparison/strategy-heatmap adversarial-projection)}
     {:id :forensics :label "Forensics"
      :content [:div.prf-grid.prf-grid-2
                [:section.prf-card
                 [:h2 "Manifest relationship explorer"]
                 [:p.prf-caption "These are the separate pro-rata application relationships recorded in manifest-application-v1.edn. They are fixture-declared, not the protected-withdrawal application's own manifest."]
                 (cytoscape/relationship-graph manifest-graph)]
                [:section.prf-card
                 [:h2 "Observed model evidence graph"]
                 [:p.prf-caption "This graph follows the retained synthetic case through the two model outputs into their exact comparison. Observed model relationships do not imply independent verification."]
                 (cytoscape/relationship-graph model-evidence-graph)]
                [:section.prf-card
                 [:h2 "Canonical inputs and evidence"]
                 (evidence/artifact-inspector
                  {:identity "resolver-sim.research.withdrawal/reference-case"
                   :title "Synthetic withdrawal input"
                   :status :observed :media-type "model input"
                   :content (pr-str case-input)})
                 (evidence/artifact-inspector
                  {:identity "data/reference-fixtures/manifest-application-v1.edn"
                   :title "Separate pro-rata manifest relationship fixture"
                   :status :candidate :media-type "reference fixture"
                   :content (pr-str manifest-reference)
                   :href "/notebooks/manifest_to_outcome"})
                 (ui/evidence-drawer {:title "Qualification limits"
                                      :artifacts [{:label "Manifest fixture status"
                                                   :status :unknown
                                                   :identity (name (:fixture/status manifest-reference))}
                                                  {:label "SIM-R06 concept coverage"
                                                   :status :not-run
                                                   :identity "Coverage artifact not attached"}
                                                  {:label "Proof admission"
                                                   :status :not-run
                                                   :identity "Not exercised in the local reservation reference"}]})]]}])
   (ui/provenance-footer {:source-revision "1b78c9a1d18be920539a40eb10130a3428a66376"
                          :run-root "Deterministic model reference; local-EVM report retained at data/reference-fixtures/protected-capital-reservation-local-run-v1.json"
                          :reproduction "From the repository root: bin/prf-notebooks run withdrawal-observatory --with-prf-host"})]))
