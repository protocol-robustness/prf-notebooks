;; # Sew Protocol Research — Navigation Hub
;;
;; **Central landing page for all protocol research notebooks.**
;;
;; Navigate by: security area · threat category · audience role · status
;;
;; Audience: Auditors, Protocol Researchers, Grant Reviewers, Governance Participants

^{:nextjournal.clerk/visibility {:code :fold}
  :nextjournal.clerk/dark-mode true}
(ns notebooks.index
  (:require [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [resolver-sim.notebook-support.nav :as nav]
            [resolver-sim.notebook-support.common :as common]))

;; ---

(defn- registry-entry
  "Look up a notebook entry from data/notebooks.edn by :id."
  [id]
  (let [registry (common/read-edn "data/notebooks.edn")]
    (first (filter #(= (:id %) id) (:notebooks registry)))))

(defn- shortfall-learning-path []
  (get-in (common/read-edn "data/notebooks.edn")
          [:curated-collections :shortfall-v1]))

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(clerk/html
 [:div
  ;; page header
  [:div {:style {:background "#0f172a" :color "#f8fafc"
                 :padding "24px 28px" :borderRadius "8px" :marginBottom "24px"}}
   [:h1 {:style {:margin "0 0 6px" :fontSize "1.5em" :fontWeight "800"
                  :fontFamily "monospace" :letterSpacing "0.04em"}}
    "Sew Protocol — Research Navigation Hub"]
   [:p {:style {:margin "0" :color "#94a3b8" :fontSize "0.83em" :lineHeight "1.6"}}
    "Structured research workspace for protocol security, adversarial simulation, "
    "economic analysis, and evidence provenance. "
    [:strong {:style {:color "#e2e8f0"}} (str (nav/notebook-count) " notebooks")] " across research domains. "
    "Navigate by category, threat, or audience role."]
   [:div {:style {:display "flex" :gap "16px" :marginTop "14px" :flexWrap "wrap"}}
    (for [[label href icon]
           [            ["Verification Overview"   "notebooks/verification_overview"           "✅"]
            ["Evidence Workbook"       "notebooks/report"                          "🛡️"]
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

  ;; Curated shortfall path reuses existing notebooks. Its scope labels and
  ;; statement summaries come from the registry so unknown evidence stays visible.
  (let [{:keys [title summary entries]} (shortfall-learning-path)]
    (when (seq entries)
      [:section {:aria-label title :style {:marginBottom "28px"}}
       [:h2 {:style {:fontFamily "monospace" :fontSize "1.1em" :color "#7ADDDC"}}
        title]
       [:p {:style {:color "#94a3b8" :fontSize "0.85em" :lineHeight "1.6"}}
        summary]
       [:div {:style {:display "grid" :gridTemplateColumns "repeat(auto-fit, minmax(280px, 1fr))" :gap "12px"}}
        (for [{:keys [id title question takeaway classification statement reproduction members]} entries
              :let [primary (registry-entry (first members))]]
          [:article {:key (name id)
                     :style {:background "#0f172a" :border "1px solid #334155"
                             :borderRadius "8px" :padding "14px"}}
           [:h3 {:style {:margin "0 0 8px" :fontSize "0.95em"}}
            (if primary
              [:a {:href (str/replace (:path primary) #"\.clj$" "")
                   :style {:color "#7ADDDC" :textDecoration "none"}}
               title]
              title)]
           [:p {:style {:fontSize "0.78em" :color "#e2e8f0" :margin "6px 0"}}
            [:strong "Question: "] question]
           [:p {:style {:fontSize "0.78em" :color "#cbd5e1" :margin "6px 0"}}
            [:strong "Takeaway: "] takeaway]
           [:p {:style {:fontSize "0.72em" :color "#fbbf24" :margin "6px 0"}}
            [:strong "Scope: "] classification]
           [:p {:style {:fontSize "0.75em" :color "#cbd5e1" :margin "6px 0"}}
            [:strong "Statement: "] statement]
           [:p {:style {:fontSize "0.68em" :color "#94a3b8" :margin "8px 0"}}
            [:strong "Reproduce: "] [:code reproduction]]
           [:nav {:aria-label (str title " related notebooks")
                  :style {:display "flex" :gap "10px" :flexWrap "wrap" :marginTop "8px"}}
            (for [member-id members
                  :let [member (registry-entry member-id)]
                  :when member]
              [:a {:key (name member-id)
                   :href (str/replace (:path member) #"\.clj$" "")
                   :style {:fontSize "0.72em" :color "#7ADDDC"}}
               (:title member)])]])]]))

  ;; recently added section
  (let [recent-ids [:network-checkpoint-head-observation :read-only-reachability :reachability-and-ratification :verification-overview :resubmission-chain :canonical-cancellation
                    :not-admitted :demo-not-admitted :demo-reorder-chain
                    :clean-room-not-admitted :canonical-framing
                    :evaluate-pro-rata-allocation :pro-rata-allocation-result
                    :ef-demo-pro-rata-allocation :not-governance
                    :partial-liquidity-recovery :yield-shortfall-partial-withdrawal-fills]
        entries (keep registry-entry recent-ids)]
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
  (nav/notebook-hub)])
