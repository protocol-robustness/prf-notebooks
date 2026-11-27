^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold}
  :nextjournal.clerk/dark-mode true}
(ns notebooks.yield-demo
  "Yield Shortfall Handling Demo: Data-Driven General Yield.
   Targeted at non-expert readers evaluating the Protocol Robustness Framework."
  (:require [nextjournal.clerk :as clerk]
            [clojure.string :as str]
            [resolver-sim.notebook-support.yield-scenarios :as ys]
            [resolver-sim.protocols.yield :as yp]
            [resolver-sim.contract-model.replay :as replay]
            [resolver-sim.scenario.normalize :as normalize]))

;; # Yield Shortfall Handling Demo: Data-Driven General Yield
;;
;; This notebook demonstrates how the **Protocol Robustness Framework** handles yield shortfall situations using the **General Yield Module**.
;;
;; Unlike basic simulation models that use hardcoded "if/then" logic, our framework uses a **fully data-driven yield engine**. This means the behavior of the yield source—including its interest rates, liquidity constraints, and withdrawal policies—is injected via external data artifacts (like market schedules or risk monitors) rather than fixed in code.
;;
;; In this model, a yield shortfall means the modeled available liquidity is below the modeled withdrawal amount. The replay does not establish the state of an external yield source or whether funds were transferred.
;;
;; The goal of this demonstration is to make the replay inspectable: **what the model expected, what it modeled as available, what it modeled as fulfilled or deferred, and what evidence was recorded.** Actual transfers remain unknown unless a transfer receipt is present.

;; ## 1. What to look for
;;
;; Use this guide to understand the key concepts presented in the scenarios below.

(clerk/table
  {"Concept" ["Principal" "Accrued yield" "Available liquidity" "Transfer paid" "Model fulfilled" "Deferred" "Shortfall affected" "Evidence output"]
  "Meaning" ["Original amount deposited or protected"
             "Yield expected from the data-driven engine"
             "Amount the model records as available under its configured data"
             "Observed transfer amount when a receipt is present; otherwise unknown"
             "Amount the replay model records as fulfilled; this does not establish a transfer"
             "Modeled amount not fulfilled immediately; later recovery is not inferred"
             "Whether the position records a shortfall state"
             "Structured trace / summary showing the replay outcome"]})

;; --- Mechanism Diagram ---

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(clerk/html
 [:div {:style {:fontFamily "sans-serif" :marginTop "20px" :marginBottom "40px" :color "#1e293b"}}
  [:h3 "The Data-Driven Mechanism"]
  [:div {:style {:display "flex" :flexDirection "column" :alignItems "center" :gap "10px"}}
   [:div {:style {:border "1px solid #cbd5e1" :padding "8px 20px" :borderRadius "4px" :background "#f8fafc"}} "Deposit"]
   [:div "↓"]
   [:div {:style {:border "1px solid #cbd5e1" :padding "8px 20px" :borderRadius "4px" :background "#f8fafc"}} "Yield accrues from data-driven engine"]
   [:div "↓"]
   [:div {:style {:border "1px solid #cbd5e1" :padding "8px 20px" :borderRadius "4px" :background "#f8fafc"}} "Withdrawal / claim requested"]
   [:div "↓"]
   [:div {:style {:border "1px solid #94a3b8" :padding "8px 20px" :borderRadius "4px" :background "#e2e8f0" :fontWeight "bold"}} "Apply data-driven Policy (Liquidity check)"]
   [:div "↓"]
   [:div {:style {:display "grid" :gridTemplateColumns "1fr 1fr 1fr" :gap "15px" :width "100%"}}
    [:div {:style {:border "1px solid #10b981" :padding "10px" :borderRadius "4px" :background "#ecfdf5" :fontSize "12px"}}
     [:strong "Full modeled liquidity"] [:br] "Model fulfills full amount" [:br] "No shortfall state recorded" [:br] "No deferred amount recorded"]
    [:div {:style {:border "1px solid #f59e0b" :padding "10px" :borderRadius "4px" :background "#fffbeb" :fontSize "12px"}}
     [:strong "Partial modeled liquidity"] [:br] "Model records partial fulfillment" [:br] "Record shortfall state" [:br] "Track modeled deferred amount"]
    [:div {:style {:border "1px solid #ef4444" :padding "10px" :borderRadius "4px" :background "#fff1f2" :fontSize "12px"}}
     [:strong "No modeled liquidity"] [:br] "Model records no fulfillment" [:br] "Record shortfall state" [:br] "Track modeled deferred amount"]]
   [:div "↓"]
   [:div {:style {:border "1px solid #3b82f6" :padding "8px 20px" :borderRadius "4px" :background "#eff6ff" :fontWeight "bold"}} "Replay trace records modeled transitions; no transfer receipt is shown"]]])

;; --- Data Transformation (View Model) ---

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(defn- get-user-position [world]
  (let [positions (or (get world :yield-positions) (get world :yield/positions))]
    (get positions "user-1")))

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(defn build-view-model [scenario title reader-outcome]
  (let [normalized (normalize/normalize-scenario scenario)
        result (replay/replay-yield-scenario yp/protocol normalized)
        world (:world result)
        pos (get-user-position world)
        principal (:principal pos)
        realized (:realized-yield pos)
        unrealized (:unrealized-yield pos)
        shortfall (get pos :shortfall)
        deferred (:deferred-amount shortfall)
        fulfilled (:fulfilled-amount shortfall)
        haircut (:haircut-amount shortfall)
        status (get pos :status)
        shortfall? (cond
                     (contains? pos :shortfall-affected?) (:shortfall-affected? pos)
                     (or (number? deferred) (number? haircut))
                     (or (pos? (or deferred 0)) (pos? (or haircut 0)))
                     :else nil)
        recovery-events (filter #(contains? #{"yield_recover_liquidity" "yield_claim_deferred"}
                                             (let [action (:action %)]
                                               (if (keyword? action) (name action) (str action))))
                                (:events normalized))
        reclaimed (or (:reclaimed-amount pos) (:reclaimed-amount shortfall))]
    {:demo/title title
     :scenario/id (:scenario-id normalized)
     :yield/model "gen-yield"
     :yield/source "data-driven engine"
     :amount/principal (when (number? principal) (double principal))
     :amount/expected-yield (when (and (number? realized) (number? unrealized))
                              (+ (double realized) (double unrealized)))
     :amount/expected-total (when (and (number? principal)
                                      (number? realized)
                                      (number? unrealized))
                              (+ (double principal) (double realized) (double unrealized)))
     :liquidity/available (when (number? (:available-ratio shortfall))
                            (:available-ratio shortfall))
     ;; The replay projection has no transfer receipt; don't report accounting
     ;; fulfillment as a transfer that was actually paid.
     :outcome/fulfilled (when (number? fulfilled) (double fulfilled))
     :outcome/paid-now nil
     :outcome/deferred deferred
     :outcome/reclaimed reclaimed
     :outcome/haircut haircut
     :outcome/position-status status
     :outcome/shortfall-affected shortfall?
     :outcome/final-loss (when (number? haircut) (pos? haircut))
     :outcome/recovery-requested? (boolean (seq recovery-events))
     :evidence/trace (get-in result [:trace])
     :evidence/replay-outcome (:outcome result)
     :evidence/invariants (:invariant-results result)
     :reader/outcome reader-outcome
     :raw/result result
     :raw/scenario scenario}))

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(defn- format-usd [n]
  (if (number? n)
    (format "$%,.2f USDC" (double n))
    "n/a"))

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(defn- status-label [x]
  (if (some? x) (if (keyword? x) (name x) (str x)) "unknown"))

;; --- Visualization Components ---

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(defn outcome-box [vm]
  (let [pass? (= :pass (get-in vm [:raw/result :outcome]))
        shortfall? (:outcome/shortfall-affected vm)
        color (cond (nil? shortfall?) "#64748b"
                    (not shortfall?) "#10b981"
                    (nil? (:outcome/final-loss vm)) "#64748b"
                    (not (:outcome/final-loss vm)) "#f59e0b"
                    :else "#ef4444")
        bg (cond (nil? shortfall?) "#f1f5f9"
                 (not shortfall?) "#ecfdf5"
                 (nil? (:outcome/final-loss vm)) "#f1f5f9"
                 (not (:outcome/final-loss vm)) "#fffbeb"
                 :else "#fff1f2")
        icon (cond (nil? shortfall?) "❔ "
                   (not shortfall?) "✅ "
                   (nil? (:outcome/final-loss vm)) "❔ "
                   (not (:outcome/final-loss vm)) "⚠️ "
                   :else "🚨 ")]
    (clerk/html
     [:div {:style {:padding "20px" :borderRadius "8px" :marginBottom "20px"
                    :background bg :border (str "2px solid " color)}}
      [:div {:style {:fontSize "18px" :fontWeight "bold" :color color}}
       (str icon (:demo/title vm))]
      [:div {:style {:fontSize "14px" :marginTop "8px" :color "#4b5563" :fontWeight "500"}}
       (str "Replay: " (status-label (:evidence/replay-outcome vm))
            " · Position: " (status-label (:outcome/position-status vm))
            " · " (:reader/outcome vm))]])))

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(defn expected-vs-actual [vm]
  (let [expected (:amount/expected-total vm)
        actual (:outcome/paid-now vm)
        deferred (:outcome/deferred vm)]
    (clerk/html
     [:div {:style {:marginTop "20px" :marginBottom "20px" :fontFamily "monospace"}}
      [:div {:style {:display "flex" :alignItems "center" :marginBottom "5px"}}
       [:div {:style {:width "120px" :fontSize "12px"}} "Expected total"]
        [:div {:style {:background "#e2e8f0" :height "20px" :width "300px" :borderRadius "2px"}}
        (when (number? expected)
          [:div {:style {:background "#3b82f6" :height "100%" :width "100%" :borderRadius "2px"}}])]
       [:div {:style {:marginLeft "10px" :fontSize "12px" :fontWeight "bold"}} (format-usd expected)]]
      [:div {:style {:display "flex" :alignItems "center" :marginBottom "5px"}}
       [:div {:style {:width "120px" :fontSize "12px"}} "Paid now (transfer)"]
       [:div {:style {:background "#e2e8f0" :height "20px" :width "300px" :borderRadius "2px"}}
        (when (and (number? actual) (number? expected) (pos? expected))
          [:div {:style {:background "#10b981" :height "100%" :width (str (int (* 100 (/ actual expected))) "%") :borderRadius "2px"}}])]
       [:div {:style {:marginLeft "10px" :fontSize "12px" :fontWeight "bold"}} (format-usd actual)]]
      [:div {:style {:display "flex" :alignItems "center" :marginBottom "5px"}}
       [:div {:style {:width "120px" :fontSize "12px"}} "Model fulfilled"]
       [:div {:style {:marginLeft "10px" :fontSize "12px" :fontWeight "bold"}} (format-usd (:outcome/fulfilled vm))]]
      (when (and (number? deferred) (pos? deferred))
        [:div {:style {:display "flex" :alignItems "center"}}
         [:div {:style {:width "120px" :fontSize "12px"}} "Deferred"]
         [:div {:style {:background "#e2e8f0" :height "20px" :width "300px" :borderRadius "2px"}}
           [:div {:style {:background "#f59e0b" :height "100%" :width (str (int (* 100 (if (pos? expected) (/ deferred expected) 0))) "%") :borderRadius "2px"}}]]
         [:div {:style {:marginLeft "10px" :fontSize "12px" :fontWeight "bold"}} (format-usd deferred)]])])))

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(defn outcome-classification [vm]
  (clerk/html
   [:div {:style {:background "#f8fafc" :padding "15px" :borderRadius "6px" :border "1px solid #cbd5e1" :marginTop "20px"}}
    [:h4 {:style {:margin "0 0 10px 0" :fontSize "14px"}} "Outcome Classification"]
    [:div {:style {:display "grid" :gridTemplateColumns "160px 1fr" :gap "8px" :fontSize "13px"}}
     [:span {:style {:color "#64748b"}} "Shortfall affected:"] [:strong (status-label (:outcome/shortfall-affected vm))]
     [:span {:style {:color "#64748b"}} "Transfer paid now:"] [:strong (format-usd (:outcome/paid-now vm))]
     [:span {:style {:color "#64748b"}} "Model fulfilled:"] [:strong (format-usd (:outcome/fulfilled vm))]
     [:span {:style {:color "#64748b"}} "Deferred amount:"] [:strong (format-usd (:outcome/deferred vm))]
     [:span {:style {:color "#64748b"}} "Haircut:"] [:strong (format-usd (:outcome/haircut vm))]
     [:span {:style {:color "#64748b"}} "Final loss:"] [:strong (status-label (:outcome/final-loss vm))]
     [:span {:style {:color "#64748b"}} "Recovery action requested:"] [:strong (if (:outcome/recovery-requested? vm) "YES" "NO")]
     [:span {:style {:color "#64748b"}} "Reclaimed amount:"] [:strong (format-usd (:outcome/reclaimed vm))]
     [:span {:style {:color "#64748b"}} "Evidence:"] [:span "Replay trace; transfer receipt unavailable"]]]))

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(defn scenario-inputs [vm]
  (clerk/table
   (map (fn [[k v]] {"Input" k "Value" v})
        [["Token" "USDC"]
         ["Principal" (format-usd (:amount/principal vm))]
         ["Yield model" (:yield/model vm)]
         ["Source" (:yield/source vm)]
         ["Expected yield" (format-usd (:amount/expected-yield vm))]
         ["Liquidity ratio" (if (number? (:liquidity/available vm))
                               (format "%.2f" (double (:liquidity/available vm)))
                               "unknown")]])))

;; --- 1. Scenario A — Healthy yield path ---
;;
;; **Purpose:** Establish the baseline.
;;
;; In the healthy case, expected yield and available liquidity match. The framework records a clean yield lifecycle using its data-driven engine.

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(def vm-a
  (build-view-model
   {:scenario-id "scenario-a-healthy"
    :schema-version "1.0"
    :agents [{:id "user-1" :address "0xUser1"}]
    :yield-config {:modules {"aave-v3" {:tokens {"USDC" {:apy 0.05 :liquidity-mode "available"}}}}}
    :events [{:seq 0 :time 1000 :agent "user-1" :action "yield_deposit" :params {:token "USDC" :amount 10000}}
             {:seq 1 :time 31537000 :agent "user-1" :action "yield_accrue" :params {:token "USDC" :dt 31536000}}
             {:seq 2 :time 31538000 :agent "user-1" :action "yield_withdraw" :params {:token "USDC"}}] }
   "Healthy yield withdrawal"
   "The replay records a healthy withdrawal transition. No transfer receipt is present, so the amount actually paid is unknown."))

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(outcome-box vm-a)
(expected-vs-actual vm-a)
(outcome-classification vm-a)

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(clerk/html
 [:details {:style {:background "#f1f5f9" :padding "12px" :borderRadius "6px" :marginTop "10px"}}
  [:summary {:style {:cursor "pointer" :fontWeight "bold" :color "#475569"}} "Scenario Details (EDN & Trace)"]
  [:div {:style {:marginTop "12px"}}
   [:h5 "Scenario Inputs"]
   (scenario-inputs vm-a)
   [:h5 "Raw Scenario EDN"]
   (clerk/code (:raw/scenario vm-a))
   [:h5 "Full Event Trace"]
   (clerk/code (mapv #(select-keys % [:seq :time :action :result :params]) (:evidence/trace vm-a)))]])

(clerk/md "---")

;; --- 2. Scenario B — Yield shortfall ---
;;
;; **Purpose:** Demonstrate how the replay represents a modeled deferred amount.
;;
;; A modeled shortfall is not by itself a final loss. This replay records position fields according to its configured policy; it does not verify an external obligation or transfer.

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(def vm-b
  (build-view-model
   {:scenario-id "scenario-b-shortfall"
    :schema-version "1.0"
    :agents [{:id "user-1" :address "0xUser1"}]
    :yield-config {:modules {"aave-v3" {:tokens {"USDC" {:apy 0.05 :liquidity-mode "shortfall"
                                                        :shortfall {:available-ratio 0.0}}}}}}
    :events [{:seq 0 :time 1000 :agent "user-1" :action "yield_deposit" :params {:token "USDC" :amount 10000}}
             {:seq 1 :time 31537000 :agent "user-1" :action "yield_accrue" :params {:token "USDC" :dt 31536000}}
             {:seq 2 :time 31538000 :agent "user-1" :action "yield_withdraw" :params {:token "USDC"}}] }
   "Yield shortfall"
   "The replay models zero available liquidity and a deferred amount. This does not establish whether a transfer occurred or whether the deferred amount can later be recovered."))

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(outcome-box vm-b)
(expected-vs-actual vm-b)
(outcome-classification vm-b)

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(clerk/html
 [:details {:style {:background "#f1f5f9" :padding "12px" :borderRadius "6px" :marginTop "10px"}}
  [:summary {:style {:cursor "pointer" :fontWeight "bold" :color "#475569"}} "Scenario Details (EDN & Trace)"]
  [:div {:style {:marginTop "12px"}}
   [:h5 "Scenario Inputs"]
   (scenario-inputs vm-b)
   [:h5 "Raw Scenario EDN"]
   (clerk/code (:raw/scenario vm-b))
   [:h5 "Full Event Trace"]
   (clerk/code (mapv #(select-keys % [:seq :time :action :result :params]) (:evidence/trace vm-b)))]])

(clerk/md "---")

;; --- 3. Scenario C — Partial fill ---
;;
;; **Purpose:** Show that the model can handle non-binary outcomes.
;;
;; What happens when the replay model records only part of the requested amount as fulfilled? The position view may record a deferred amount, but this replay has no transfer receipt; it does not establish that funds were actually paid or that the deferred amount is recoverable.

^{:nextjournal.clerk/visibility {:code :hide :result :hide}}
(def vm-c
  (build-view-model
   {:scenario-id "scenario-c-partial"
    :schema-version "1.0"
    :agents [{:id "user-1" :address "0xUser1"}]
    :yield-config {:modules {"aave-v3" {:tokens {"USDC" {:apy 0.05 :liquidity-mode "available"
                                                        :failure-modes ["partial-liquidity"]
                                                        :shortfall {:available-ratio 0.74}}}}}}
    :events [{:seq 0 :time 1000 :agent "user-1" :action "yield_deposit" :params {:token "USDC" :amount 10000}}
             {:seq 1 :time 31537000 :agent "user-1" :action "yield_accrue" :params {:token "USDC" :dt 31536000}}
             {:seq 2 :time 31538000 :agent "user-1" :action "yield_withdraw" :params {:token "USDC"}}] }
   "Partial-fill withdrawal"
   "The replay models partial fulfillment and records its position fields. No transfer receipt is present, so actual payout is unknown; deferred value alone does not establish recoverability."))

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(outcome-box vm-c)
(expected-vs-actual vm-c)
(outcome-classification vm-c)

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(clerk/html
 [:details {:style {:background "#f1f5f9" :padding "12px" :borderRadius "6px" :marginTop "10px"}}
  [:summary {:style {:cursor "pointer" :fontWeight "bold" :color "#475569"}} "Scenario Details (EDN & Trace)"]
  [:div {:style {:marginTop "12px"}}
   [:h5 "Scenario Inputs"]
   (scenario-inputs vm-c)
   [:h5 "Raw Scenario EDN"]
   (clerk/code (:raw/scenario vm-c))
   [:h5 "Full Event Trace"]
   (clerk/code (mapv #(select-keys % [:seq :time :action :result :params]) (:evidence/trace vm-c)))]])

;; ## 2. Outcome Comparison
;;
;; The comparison below shows reported replay fields. Unknown values remain unknown; transfer amounts are shown only when an observed receipt exists.

(clerk/table
 (map (fn [vm]
        {"Scenario" (:demo/title vm)
         "Model position total" (format-usd (:amount/expected-total vm))
         "Transfer paid (receipt)" (format-usd (:outcome/paid-now vm))
         "Deferred" (format-usd (:outcome/deferred vm))
         "Shortfall affected" (status-label (:outcome/shortfall-affected vm))
         "Final loss" (status-label (:outcome/final-loss vm))})
      [vm-a vm-b vm-c]))

;; ## 3. Conclusion
;;
;; The replay trace and position view show the model's recorded behavior when liquidity is constrained. They do not establish external transfers or future recovery.
;;
;; **Scope:** This page reports replay outcome, position status, model fulfillment, deferred amount, haircut, and any reclaimed amount present in the replay. Missing values remain unknown. Actual transfer payment and future recoverability require separate evidence not present here.
