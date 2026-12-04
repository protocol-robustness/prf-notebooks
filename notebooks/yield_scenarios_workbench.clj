^{:nextjournal.clerk/visibility {:code :fold}
  :nextjournal.clerk/dark-mode true}
(ns notebooks.yield-scenarios-workbench
  "Demo workbench for yield-provider JSON scenarios (workbench v2 visuals)."
  (:require [nextjournal.clerk :as clerk]
            [resolver-sim.notebook-support.workbench-v2-styles :as wb]
            [resolver-sim.notebook-support.yield-scenarios :as ys]))

;; # Yield Provider Scenarios — Demo Workbench
;;
;; **Purpose:** Present Y01–Y06 at a glance for demos and reviews — no Sew escrow context required.
;;
;; Each card replays its JSON scenario live via `yield-v1` and shows the event spine + headline metrics.

^{:nextjournal.clerk/visibility {:code :hide :result :show}
  :nextjournal.clerk/no-cache true}
(def suite-summary (ys/run-provider-suite!))

^{:nextjournal.clerk/sync true
  :nextjournal.clerk/visibility {:code :hide :result :show}}
(defonce !selected-scenario-id
  (atom (get-in (first (:results suite-summary)) [:scenario :scenario-id])))

(defn- entry-by-id [summary sid]
  (some #(when (= sid (:scenario-id (:scenario %))) %) (:results summary)))

(defn- suite-coverage-hiccup [summary]
  (let [requested (:total summary)
        returned (count (:results summary))
        passed (:passed summary)
        failed (when (and (number? returned) (number? passed)) (- returned passed))]
    [:div {:style {:marginTop "12px" :padding "10px 14px"
                   :border "1px solid #334155" :borderRadius "6px"
                   :background "#0f172a" :fontSize "12px" :color "#cbd5e1"}}
     [:strong "Requested / returned replay coverage: "]
     (str (if (number? requested) requested "unknown") " / " returned
          " scenarios; " (if (number? passed) passed "unknown") " passed; "
          (if (number? failed) failed "unknown") " failed or errored.")
     " Each scenario card retains its replay outcome; notebook rendering does not convert a failed replay into a suite pass."
     [:details {:style {:marginTop "8px"}}
      [:summary {:style {:cursor "pointer"}} "Per-scenario replay dispositions"]
      [:ul {:style {:margin "6px 0" :paddingLeft "20px"}}
       (for [entry (:results summary)
             :let [replay-result (:replay-result entry)
                   outcome (:outcome entry)
                   halt-reason (or (:halt-reason entry) (:halt-reason replay-result))
                   error (:error entry)]]
         [:li {:key (str (:scenario-id entry))}
          (str (:scenario-id entry) ": " (or (some-> outcome name) "unknown")
               (when halt-reason (str " · halt " halt-reason))
               (when error (str " · error " error)))])]]]))

^{:nextjournal.clerk/visibility {:code :hide :result :show}
  :nextjournal.clerk/width :full}
(clerk/html
 (wb/workbench-shell
  [:<>
   (ys/gallery-hiccup suite-summary)
   (suite-coverage-hiccup suite-summary)

   [:div.grid-layout {:style {:margin-top "32px"}}
    [:div.card {:style {:grid-column "span 12"}}
     [:div.card-title "Step-by-step trace"]
     [:div {:style {:fontSize "12px" :color "#94a3b8" :marginBottom "16px"}}
      "Pick a scenario to show the full replay trace (Clerk-synchronized selection)."]
     [:div.select-row
      [:select {:value (str @!selected-scenario-id)
                :on-change #(reset! !selected-scenario-id (.. % -target -value))}
       (for [e (ys/sort-entries-demo-order (:results suite-summary))
             :let [sid (:scenario-id (:scenario e))
                   demo (:demo e)]]
         [:option {:key sid :value sid}
          (str (:code demo) " — " (:headline demo))])]]
     (ys/detail-panel-hiccup (entry-by-id suite-summary @!selected-scenario-id))]]]))
