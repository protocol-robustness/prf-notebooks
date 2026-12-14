(ns prf.notebooks.visual-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [prf.notebooks.visual.components :as components]
            [prf.notebooks.visual.cytoscape :as cytoscape]
            [prf.notebooks.visual.echarts :as echarts]
            [prf.notebooks.visual.evidence :as evidence]
            [prf.notebooks.visual.progression :as progression]
            [prf.notebooks.visual.comparison :as comparison]
            [prf.notebooks.visual.theme :as theme]))

(deftest economic-flow-keeps-exact-values-and-evidence-metadata
  (let [projection (echarts/economic-flow-options
                    {:unit :synthetic-usd
                     :evidence-root "run/root"
                     :nodes [{:id :pool :label "Pool" :kind :source :asset :usd}
                             {:id :alice :label "Alice" :kind :participant :asset :usd}]
                     :links [{:source :pool :target :alice :amount "900719925474099312345"
                              :classification :realized-payment :asset :usd
                              :policy "policy-7" :operation "op-11" :evidence "receipt-3"}]})
        link (first (:links projection))]
    (is (= "900719925474099312345" (:exact-amount link)))
    (is (= "realized-payment" (:classification link)))
    (is (= "policy-7" (:policy link)))
    (is (= "op-11" (:operation link)))
    (is (= "receipt-3" (:evidence link)))
    (is (number? (:value link)) "chart coordinate is numeric but non-authoritative")))

(deftest economic-flow-refuses-unqualified-cross-asset-aggregation
  (is (thrown-with-msg?
       clojure.lang.ExceptionInfo
       #"cannot aggregate different assets"
       (echarts/economic-flow-options
        {:unit :units
         :nodes [{:id :a :label "A" :asset :token-a}
                 {:id :b :label "B" :asset :token-b}]
         :links [{:source :a :target :b :amount 1 :asset :token-a
                  :classification :transfer}]}))))

(deftest missing-comparison-values-stay-unavailable
  (let [data {:baseline-identity "Baseline FCFS"
              :candidate-identity "Protected pro-rata"
              :scope "same retained scenario" :unit :synthetic-usd
              :policies {:baseline "order" :candidate "pro-rata"}
              :invariants {:conservation true}
              :first-divergence nil :evidence []
              :participants [:alice :bob]
              :baseline {:alice 20 :bob nil}
              :candidate {:alice 10 :bob 5}
              :differences {:alice -10 :bob nil}
              :comparable? true}
        normalized (comparison/comparison-data data)
        rows (comparison/outcome-rows normalized)
        options (echarts/comparison-options
                 {:participants [:alice :bob] :baseline (:baseline data)
                  :candidate (:candidate data) :baseline-label "Baseline"
                  :candidate-label "Candidate" :unit :synthetic-usd
                  :measure-status {:alice :comparable :bob :comparable}})
        non-comparable (echarts/comparison-options
                        {:participants [:alice] :baseline {:alice 20} :candidate {:alice 10}
                         :baseline-label "A" :candidate-label "B" :unit "units"
                         :measure-status {:alice :non-comparable}})]
    (is (nil? (:baseline (second rows))))
    (is (nil? (:difference (second rows))))
    (is (= :comparable (get (:measure-status normalized) :alice)))
    (is (= "Not recorded" (get-in options [:series 0 :data 1 :exact-value])))
    (is (= "-" (get-in options [:series 0 :data 1 :value])))
    (is (= "Non-comparable" (get-in non-comparable [:series 0 :data 0 :exact-value])))
    (is (= "-" (get-in non-comparable [:series 0 :data 0 :value])))))

(deftest adversarial-heatmap-shows-the-decision-model-and-targeted-worst-cases
  (let [projection {:title "Claim-order stress test"
                    :x-label "Claim order" :y-label "Target"
                    :cases [{:case-id "alice/order-a" :x "A → B" :y "Alice"
                             :value 4 :evidence "all permutations"}]
                    :search-scope "All six claim orders"
                    :assumptions ["Only order varies."]
                    :seeds []
                    :counterexamples []
                    :decision-model {:decision-maker "Hypothetical scheduler"
                                     :objective "Minimize Alice's payment"
                                     :available-actions "All six orders"
                                     :selection-rule "Choose the order with lowest payment"
                                     :limitations "No scheduling cost or execution race. See limits."}
                    :targeted-outcomes [{:target "Alice"
                                         :selected-order "B → A"
                                         :worst-case-payment 4
                                         :protected-payment 5
                                         :difference-vs-pro-rata 1}]}
        rendered (comparison/strategy-heatmap projection)
        rendered-text (set (filter string? (tree-seq coll? seq rendered)))]
    (is (contains? rendered-text "Decision model"))
    (is (contains? rendered-text "Worst case by target claimant"))
    (is (contains? rendered-text "Hypothetical scheduler"))
    (is (contains? rendered-text "Choose the order with lowest payment"))
    (is (thrown? clojure.lang.ExceptionInfo
                 (comparison/strategy-heatmap (dissoc projection :decision-model))))))

(deftest progression-preserves-large-integers-and-unavailable-intermediate-states
  (let [data (progression/progression-data
              {:steps [{:id :start :title "Opening" :status :completed
                        :metrics {:capital {:value 900719925474099312345 :unit "units"}}
                        :operation "open" :actor "operator" :policy "policy-1"
                        :checks [] :evidence []}
                       {:id :missing :title "Intermediate observation" :status :unavailable
                        :status-reason "Not retained" :metrics {} :operation nil :actor nil
                        :policy nil :checks [] :evidence []}]
               :selected-step 0})]
    (is (= "900719925474099312345"
           (get-in data [:steps 0 :metrics :capital :value])))
    (is (= :unavailable (get-in data [:steps 1 :status])))))

(deftest relationship-graph-retains-relationship-meaning-and-status
  (let [elements (cytoscape/graph-elements
                  {:nodes [{:id :manifest :label "Manifest" :type :artifact
                            :status :unknown :identity "manifest-1"}
                           {:id :policy :label "Policy" :type :policy :status :declared}]
                   :edges [{:id :ref-1 :source :manifest :target :policy
                            :relation "references policy" :status :declared
                            :evidence "manifest-1"
                            :evidence-href "/artifacts/manifest.edn"}]})]
    (is (= "references policy" (get-in elements [:edges 0 :data :relation])))
    (is (= "declared" (get-in elements [:edges 0 :data :status])))
    (is (= "/artifacts/manifest.edn"
           (get-in elements [:edges 0 :data :evidence-href])))
    (is (= "unknown" (get-in elements [:nodes 0 :data :status])))
    (is (= "Definition not recorded" (get-in elements [:nodes 0 :data :definition])))
    (is (thrown? clojure.lang.ExceptionInfo
                 (cytoscape/graph-elements
                  {:nodes [{:id :a :label "A"}]
                   :edges [{:id :e :source :a :target :missing :relation "depends on"}]})))))

(deftest coverage-never-counts-declaration-as-a-passing-evaluation
  (is (= :counterexample
         (:result (first (evidence/coverage-data
                          [{:concept "split resistance" :declared? true
                            :exercised? true :result :counterexample}])))))
  (is (thrown? clojure.lang.ExceptionInfo
               (evidence/coverage-data
                [{:concept "recovery" :declared? true :exercised? false :result :pass}]))))

(deftest table-renders-missing-as-not-recorded-not-zero
  (let [table (components/data-table
               {:columns [{:id :amount :label "Amount"}]
                :rows [{:amount nil}]})]
    (is (some #(= "Not recorded" %)
              (tree-seq coll? seq table)))))

(deftest scoped-theme-pins-daisyui-tokens-without-global-reset
  (let [css (slurp (io/resource "visual/notebook-theme.css"))]
    (is (= "4.12.24" theme/daisyui-version))
    (is (= "5.5.1" theme/echarts-version))
    (is (= "3.30.4" theme/cytoscape-version))
    (is (.contains css ".prf-visual[data-theme=\"night\"]"))
    (is (.contains css "oklch(var(--b1))"))
    (is (not (.contains css "* { margin: 0")))
    (is (not (.contains css "html,")))))

(deftest status-indicator-maps-actual-booleans-to-pass-and-fail
  (is (= "PASS" (get-in (components/status-indicator {:status true}) [2 2])))
  (is (= "FAIL" (get-in (components/status-indicator {:status false}) [2 2]))))
