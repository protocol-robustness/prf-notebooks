;; # PRF Research Lab
;;
;; **In plain words:** An older navigation page for the research lab. The
;; registry marks it as stale; the hub is the current entry point.
;;
;;
;; **Start with a research question, then follow the evidence.**
;;
;; Navigate by: security area · threat category · audience role · status
;;
;; Audience: Auditors, Protocol Researchers, Grant Reviewers, Governance Participants

^{:nextjournal.clerk/visibility {:code :fold}
  :nextjournal.clerk/dark-mode true}
(ns notebooks.stale-index
  #:nextjournal.clerk{:visibility {:code :fold}}
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.navigation :as notebook-navigation]
            [resolver-sim.notebook-support.nav :as nav]))

;; ---

(defn- registry-data []
  (let [source-root (-> (io/resource "notebooks/index.clj")
                        io/file .toPath .getParent .getParent)
        registry-file (.resolve source-root "data/notebooks.edn")
        registry (edn/read-string (slurp (.toFile registry-file)))]
    registry))

(declare registry-entry)

(defn- runtime-data []
  (let [source-root (-> (io/resource "notebooks/index.clj")
                        io/file .toPath .getParent .getParent)
        runtime-file (.resolve source-root "data/notebook-runtime.edn")]
    (edn/read-string (slurp (.toFile runtime-file)))))

(def ^:private featured-implementation-sources
  [{:entry-id :demo-adversarial-escalation
    :sources [{:repository :sew
               :path "packages/sew-protocol-model/src/resolver_sim/protocols/sew/dispute_resolution_closure.clj"
               :label "Related Sew dispute-resolution closure model"}]
    :note "Related model only; this notebook's scripted scenario does not execute it."}
   {:entry-id :demo-short-circuit
    :sources [{:repository :prf-host :path "framework/src/resolver_sim/composition/execution.clj"
               :label "Composition execution"}
              {:repository :prf-host :path "framework/src/resolver_sim/composition/fixtures.clj"
               :label "Composition fixtures"}]}
   {:entry-id :demo-not-admitted
    :sources [{:repository :prf-host :path "framework/src/resolver_sim/assurance/custody.clj"
               :label "Custody verification"}
              {:repository :prf-host :path "framework/src/resolver_sim/assurance/admission_fixed_point.clj"
               :label "Admission fixed point"}]}
   {:entry-id :demo-reorder-chain
    :sources [{:repository :prf-host :path "framework/src/resolver_sim/demos/reorder_chain/demo.clj"
               :label "Reorder-chain demonstration"}
              {:repository :prf-host :path "framework/src/resolver_sim/demos/reorder_chain/assertions.clj"
               :label "Reorder-chain assertions"}]}
   {:entry-id :yield-shortfall-partial-withdrawal-fills
    :sources [{:repository :prf-host :path "yield_runtime_src/resolver_sim/yield/partial_fill.clj"
               :label "Partial-fill calculation"}]}
   {:entry-id :allocation-activation
    :sources [{:repository :prf-host :path "framework/src/resolver_sim/allocation/activation.clj"
               :label "Allocation activation"}
              {:repository :prf-host :path "framework/src/resolver_sim/allocation/kernel.clj"
               :label "Allocation kernel"}]}
   {:entry-id :withdrawal-policy-comparison
    :sources [{:repository :prf-host :path "framework/src/resolver_sim/research/withdrawal.clj"
               :label "Withdrawal-policy model"}]}
   {:entry-id :anatomy-of-a-transaction
    :sources [{:repository :prf-host :path "framework/src/resolver_sim/pro_rata/canonical_effects.clj"
               :label "Canonical transaction effects"}
              {:repository :prf-host :path "framework/src/resolver_sim/pro_rata/transact.clj"
               :label "Transaction execution"}]}
   {:entry-id :manifest-to-outcome
    :sources [{:repository :prf-host :path "framework/src/resolver_sim/manifest/definition.clj"
               :label "Manifest definition"}
              {:repository :prf-host :path "framework/src/resolver_sim/manifest/adapters.clj"
               :label "Manifest adapters"}
              {:repository :prf-host :path "framework/src/resolver_sim/use_cases/registry.clj"
               :label "Use-case registry"}
              {:repository :prf-host :path "framework/src/resolver_sim/allocation/kernel.clj"
               :label "Allocation kernel"}]}
   {:entry-id :pro-rata-programme-progression
    :sources [{:repository :evm :path "src/applications/shortfall/OnchainShortfallReserveV3.sol"
               :label "Pinned EVM reserve source"}
              {:repository :prf-host :path "framework/src/resolver_sim/allocation/kernel.clj"
               :label "PRF allocation kernel"}]
    :note "EVM source is linked for inspection; the notebook reports a local runner adaptation and does not claim public-chain qualification."}
   {:entry-id :pro-rata-multi-actor-rounding
    :sources [{:repository :prf-host :path "pro-rata/contract-source/resolver_sim/pro_rata_contract/contract.clj"
               :label "Portable contract model"}
              {:repository :allocation :path "clj/src/prf/pro_rata/api.clj"
               :label "Portable allocator API"}]}
   {:entry-id :independently-examine-allocation
    :sources [{:repository :prf-host :path "pro-rata/contract-source/resolver_sim/pro_rata_contract/contract.clj"
               :label "Clojure contract model"}
              {:repository :allocation :path "rust/src/result.rs"
               :label "Rust result-root conformance test"}]}
   {:entry-id :portable-pro-rata-allocation
    :sources [{:repository :allocation :path "clj/src/prf/pro_rata/api.clj"
               :label "Portable allocation API"}
              {:repository :allocation :path "rust/src/allocation.rs"
               :label "Rust allocation implementation"}]}])

(defn- source-repository [repository]
  (let [runtime (runtime-data)]
    (case repository
      :prf-host (:prf-host runtime)
      :allocation (get-in runtime [:packages :allocation])
      :sew (:sew (:external-applications runtime))
      :evm (let [fixture (-> "data/reference-fixtures/protected-capital-reservation-v1.edn"
                             io/resource slurp edn/read-string)
                 source (:source fixture)]
             {:git/url (:evm-repository source)
              :git/sha (:evm-revision source)}))))

(defn- source-url [{:keys [repository path]}]
  (let [{:git/keys [url sha]} (source-repository repository)
        base (str/replace url #"\.git$" "")]
    (when-not (and (seq base) (seq sha) (seq path))
      (throw (ex-info "Featured implementation source is missing its pinned identity"
                      {:repository repository :path path :url url :revision sha})))
    (str base "/blob/" sha "/" path)))

(defn- featured-implementation-section []
  (let [registry (registry-data)
        featured-ids (->> (:notebooks registry)
                          (filter #(get-in % [:presentation :featured?]))
                          (map :id)
                          set)
        linked-ids (set (map :entry-id featured-implementation-sources))
        _ (when-not (= featured-ids linked-ids)
            (throw (ex-info "Featured notebook source links do not match the registry"
                            {:unlinked (set/difference featured-ids linked-ids)
                             :unknown (set/difference linked-ids featured-ids)})))
        entries (map (fn [{:keys [entry-id sources note]}]
                       (let [entry (registry-entry entry-id)]
                         (when-not (and entry (seq sources))
                           (throw (ex-info "Featured notebook source link is incomplete"
                                           {:entry-id entry-id :entry? (boolean entry)})))
                         {:entry entry :sources sources :note note}))
                     featured-implementation-sources)]
    [:section {:style {:marginBottom "28px"}}
     [:h2 {:style {:fontFamily "monospace" :fontSize "1em" :color "#7ADDDC"
                   :marginBottom "8px"}}
      "Featured paths and implementation sources"]
     [:p {:style {:color "#94a3b8" :fontSize "0.8em" :lineHeight "1.5"}}
      "Source links resolve to the exact revisions pinned by each runtime profile or evidence fixture. Related sources are identified where a notebook does not execute them."]
     [:ul {:style {:paddingLeft "20px" :display "grid" :gap "8px"}}
      (for [{:keys [entry sources note]} entries]
        [:li {:key (name (:id entry)) :style {:color "#cbd5e1" :fontSize "0.82em"}}
         [:a {:href (str/replace (:path entry) #"\.clj$" "")
              :style {:color "#f8fafc"}}
          (:title entry)]
         " — "
         (interpose ", "
                    (for [{:keys [label] :as source} sources]
                      [:a {:key label :href (source-url source)
                           :style {:color "#7ADDDC"}}
                       label]))
         (when note
           [:span {:style {:display "block" :color "#94a3b8" :marginTop "3px"}}
            note])])]]))

(defn- registry-entry
  "Look up a notebook entry from data/notebooks.edn by :id."
  [id]
  (first (filter #(= (:id %) id) (:notebooks (registry-data)))))

(defn- public-security-bar [registry entries]
  [:div {:style {:background "#0f172a" :padding "12px 16px" :borderRadius "6px"
                 :marginBottom "24px"}}
   [:div {:style {:color "#94a3b8" :fontSize "0.7em" :fontWeight "700"
                  :letterSpacing "0.08em" :marginBottom "8px"}}
    "⚠ SECURITY CONCERNS QUICK-NAV"]
   [:div {:style {:display "flex" :flexWrap "wrap" :gap "6px"}}
    (for [[threat-key {:keys [label severity]}] (sort-by first (:threats registry))
          :let [notebooks-for (filter #(some #{threat-key} (:threats %)) entries)]
          :when (seq notebooks-for)
          :let [[bg fg border]
                (case severity
                  :high ["#7f1d1d" "#fca5a5" "#ef4444"]
                  :medium ["#78350f" "#fcd34d" "#f59e0b"]
                  ["#1e3a5f" "#93c5fd" "#3b82f6"])]]
      [:span {:key (name threat-key)
              :title (str (count notebooks-for) " notebook(s): "
                          (str/join ", " (map :title notebooks-for)))
              :style {:background bg :color fg :border (str "1px solid " border)
                      :borderRadius "4px" :padding "3px 10px"
                      :fontSize "0.72em" :fontWeight "600"}}
       (str label " (" (count notebooks-for) ")")])]])

(defn- public-notebook-hub []
  (let [registry (registry-data)
        entries (notebook-navigation/visitor-notebooks registry)
        categories (->> (:categories registry)
                        (sort-by (comp :order val))
                        (map key))
        hidden-count (- (count (:notebooks registry)) (count entries))]
    [:div
     [:p {:style {:color "#64748b" :fontSize "0.8em"}}
      (str "Showing " (count entries) " catalogue entries. " hidden-count
           " entry or entries requiring review are retained in the registry and qualification records, "
           "but are not linked from this visitor catalogue.")]
     (public-security-bar registry entries)
     (for [category categories]
       [:div {:key (name category)}
        (nav/category-section category entries)])]))

(def ^:private learning-paths
  [{:question "What does a registered concept describe, and what does it not enforce?"
    :entry-id :concept-configuration
    :label "Concept definitions"}
   {:question "Can we follow a real application definition to a reproducible outcome?"
    :entry-id :manifest-to-outcome
    :label "Manifest and use-case"}
   {:question "When Carol says she was not paid, what do the records establish?"
    :entry-id :pro-rata-programme-progression
    :label "Follow the money"}
   {:question "Can I use the portable allocator without loading the PRF host?"
    :entry-id :portable-pro-rata-allocation
    :label "Portable allocation package"}
   {:question "Do financial, research and Sew applications share the same allocation capability?"
    :entry-id :cross-application-pro-rata-capability
    :label "Shared application capability"}
   {:question "Can canonical encoding and hashing run as a small package on its own?"
    :entry-id :portable-canonical-package
    :label "Portable canonical package"}
   {:question "Can a second implementation reproduce this exact allocation?"
    :entry-id :independently-examine-allocation
    :label "Independent examination"}
   {:question "How do pooling, caps and rounding affect multiple participants?"
    :entry-id :pro-rata-multi-actor-rounding
    :label "Multi-actor pro-rata"}
   {:question "What happens when participants behave strategically?"
    :entry-id :withdrawal-policy-comparison
    :label "Simulation and adversarial modelling"}
   {:question "How can we tell whether a claim is supported by evidence?"
    :entry-id :research-resolution
    :label "Independent research"}
   {:question "Can different transaction histories produce the same balances?"
    :entry-id :anatomy-of-a-transaction
    :label "Transactions and effects"}])

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(clerk/html
 [:div
  ;; page header
  [:div {:style {:background "#0f172a" :color "#f8fafc"
                 :padding "24px 28px" :borderRadius "8px" :marginBottom "24px"}}
   [:h1 {:style {:margin "0 0 6px" :fontSize "1.5em" :fontWeight "800"
                  :fontFamily "monospace" :letterSpacing "0.04em"}}
    "PRF Research Lab"]
   [:p {:style {:margin "0" :color "#94a3b8" :fontSize "0.83em" :lineHeight "1.6"}}
    "Explore how protocol decisions are modelled, tested, and supported by evidence. "
    [:strong {:style {:color "#e2e8f0"}}
     (str (count (notebook-navigation/visitor-notebooks (registry-data))) " notebooks")]
    " are available in this catalogue."]
   [:div {:style {:display "flex" :gap "16px" :marginTop "14px" :flexWrap "wrap"}}
    (for [[label href icon]
            [            ["Verification Overview"   "notebooks/verification_overview"           "✅"]
            ["Protocol Provenance"     "notebooks/protocol_provenance"             "📋"]
            ["Clean-Room Corpus"       "notebooks/clean_room_not_admitted"         "📜"]
            ["Invariant Failures"      "notebooks/invariant_failures"              "🔍"]
            ["Workbench v2"            "notebooks/workbench_v2"                    "🔧"]
            ["Security Validation"     "notebooks/security_validation"             "🛡️"]
            ["Pro-Rata Allocation"     "notebooks/pro_rata_allocation_result"      "📐"]
            ["Not Admitted"            "notebooks/not_admitted"                    "⛔"]
            ["Demo: Changed Result"    "notebooks/demo_not_admitted"               "🔁"]
            ["Demo: Reorder"           "notebooks/demo_reorder_chain"              "🔀"]
            ["Resubmission Chain"      "notebooks/resubmission_chain"              "⛓️"]
            ["Read-only Reachability" "notebooks/read_only_reachability" "🧭"]
            ["Reachability & Ratification" "notebooks/reachability_and_ratification" "🔗"]
            ["Checkpoint Head Observation" "notebooks/network_checkpoint_head_observation" "🌐"]
            ["Allocation Activation"   "notebooks/allocation_activation"           "✅"]
            ["Authorization Chain"      "notebooks/authorization_chain"            "🔗"]
            ["Yield Scenarios"         "notebooks/yield_scenarios_workbench"       "📈"]
            ["Benchmark Report"        "notebooks/benchmark_protocol_robustness"   "📊"]
            ["Appeal Analysis"         "notebooks/appeal_analysis"                 "⚖️"]]]
      [:a {:key   label :href href
           :style {:background "#1e293b" :border "1px solid #334155"
                   :borderRadius "5px" :padding "5px 12px"
                   :fontSize "0.78em" :color "#e2e8f0" :textDecoration "none"
                   :fontFamily "monospace"}}
       (str icon " " label)])]]

  ;; newcomer learning paths; notebook destinations remain registry-backed
    (let [visitor-ids (set (map :id (notebook-navigation/visitor-notebooks
                                     (registry-data))))
          paths (keep (fn [{:keys [entry-id] :as path}]
                        (when (contains? visitor-ids entry-id)
                          (when-let [entry (registry-entry entry-id)]
                            (assoc path :entry entry))))
                      learning-paths)]
    [:section {:style {:marginBottom "28px"}}
     [:h2 {:style {:fontFamily "monospace" :fontSize "1.05em" :color "#e2e8f0"
                   :marginBottom "6px"}}
      "Start with a question"]
     [:p {:style {:margin "0 0 14px" :fontSize "0.85em" :color "#94a3b8"}}
      "Start with concept definitions and a manifest-linked use-case, then follow the other runnable research paths. The Sew allocation example uses a separately pinned external-application runtime profile and passes its local notebook run."]
     [:div {:style {:display "grid" :gridTemplateColumns "repeat(auto-fit, minmax(220px, 1fr))" :gap "12px"}}
      (for [{:keys [question label entry]} paths]
        (let [href (str/replace (:path entry) #"\.clj$" "")]
          [:a {:key (name (:id entry)) :href href
               :style {:display "block" :background "#0f172a" :border "1px solid #334155"
                       :borderRadius "6px" :padding "14px" :textDecoration "none"}}
           [:span {:style {:display "block" :color "#7ADDDC" :fontSize "0.72em"
                           :fontFamily "monospace" :marginBottom "8px"}}
            label]
           [:strong {:style {:display "block" :color "#f8fafc" :fontSize "0.9em"
                             :lineHeight "1.45"}}
            question]
           [:span {:style {:display "block" :color "#94a3b8" :fontSize "0.72em"
                           :marginTop "10px"}}
            (str "Open: " (:title entry) " →")]]))]])

  (featured-implementation-section)

  ;; recently added section
  (let [recent-ids [:network-checkpoint-head-observation :read-only-reachability :reachability-and-ratification :verification-overview :resubmission-chain :canonical-cancellation
                    :not-admitted :demo-not-admitted :demo-reorder-chain
                    :clean-room-not-admitted :canonical-framing
                    :evaluate-pro-rata-allocation :pro-rata-allocation-result
                    :not-governance
                    :partial-liquidity-recovery :yield-shortfall-partial-withdrawal-fills]
        visitor-ids (set (map :id (notebook-navigation/visitor-notebooks
                                   (registry-data))))
        entries (keep (fn [id]
                        (when (contains? visitor-ids id)
                          (registry-entry id)))
                      recent-ids)]
    (when (seq entries)
      [:div {:style {:marginBottom "24px"}}
       [:h2 {:style {:fontFamily "monospace" :fontSize "1em" :fontWeight "700"
                     :color "#7ADDDC" :letterSpacing "0.04em" :marginBottom "12px"}}
        "📌 Recently Added"]
       [:div {:style {:display "grid" :gridTemplateColumns "repeat(auto-fill, minmax(280px, 1fr))" :gap "12px"}}
        (for [e entries]
          (let [href (str/replace (:path e) #"\.clj$" "")]
            [:div {:key (name (:id e))
                   :style {:background "#0f172a" :border "1px solid #134e4a"
                           :borderRadius "6px" :padding "12px 14px"}}
             [:a {:href href :style {:fontWeight "700" :fontSize "0.85em" :color "#7ADDDC"
                                     :textDecoration "none" :display "block" :marginBottom "4px"}}
              (:title e)]
             [:p {:style {:margin "0" :fontSize "0.75em" :color "#94a3b8" :lineHeight "1.5"}}
              (:summary e)]]))]]))

  ;; hub grid
  (public-notebook-hub)])
