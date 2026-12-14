(ns prf.notebooks.simulation
  "Read-only presentation components for existing simulation outputs."
  (:require [clojure.set :as set]
            [clojure.string :as str]))

(def ^:private required-comparison-fields
  #{:scenario-id :title :summary :parameters :participants
    :baseline-policy :alternative-policy :baseline-order :comparisons
    :checks :counterexamples :reproduction :limitations})

(defn validate-comparison!
  "Validate a simulation presentation projection without running a model."
  [{:keys [scenario-id participants comparisons reproduction checks counterexamples]
    :as projection}]
  (let [missing (set/difference required-comparison-fields
                                (set (keys projection)))
        invalid-comparisons
        (keep-indexed (fn [index comparison]
                        (when-not (and (= (count participants) (count (:order comparison)))
                                       (= (set participants) (set (:order comparison)))
                                       (map? (:baseline comparison))
                                       (map? (:alternative comparison))
                                       (map? (:exact-owner-payment-delta comparison))
                                       (map? (:accounting comparison)))
                          index))
                      comparisons)]
    (when-not (and scenario-id
                   (empty? missing)
                   (vector? participants)
                   (seq participants)
                   (= (count participants) (count (distinct participants)))
                   (vector? comparisons)
                   (seq comparisons)
                   (empty? invalid-comparisons)
                   (map? checks)
                   (every? boolean? (vals checks))
                   (vector? counterexamples)
                   (string? reproduction)
                   (vector? (:limitations projection)))
      (throw (ex-info "Simulation comparison projection is incomplete or invalid"
                      {:missing-fields missing
                       :invalid-comparison-indices (vec invalid-comparisons)})))
    projection))

(defn- policy-payout [policy owner]
  (get-in policy [:rows owner :paid]))

(defn- comparison-row [participants {:keys [order baseline alternative
                                            exact-owner-payment-delta
                                            liability-delta accounting]}]
  (into [(str/join " → " (map name order))]
        (concat
         (mapcat (fn [owner]
                   [(policy-payout baseline owner)
                    (policy-payout alternative owner)
                    (get exact-owner-payment-delta owner)])
                 participants)
         [(:liability baseline)
          (:liability alternative)
          liability-delta
          (if (and (get-in accounting [:baseline :valid?])
                   (get-in accounting [:alternative :valid?]))
            "pass"
            "fail")])))

(defn render-comparison
  "Render baseline and scenario-variation results already produced by a model."
  [{:keys [title summary parameters participants baseline-policy
           alternative-policy comparisons checks counterexamples reproduction limitations]
    :as projection}]
  (validate-comparison! projection)
  (let [headings (into ["Claim order"]
                       (concat
                        (mapcat (fn [owner]
                                  (let [owner-name (str/capitalize (name owner))]
                                    [(str owner-name " FCFS")
                                     (str owner-name " pro-rata")
                                     (str owner-name " delta")]))
                                participants)
                        ["FCFS liability" "Pro-rata liability" "Liability delta" "Accounting"]))
        header-cells (map (fn [label]
                            [:th {:key label
                                  :style {:textAlign "left" :padding "7px"
                                          :borderBottom "1px solid #475569"
                                          :color "#94a3b8"}}
                             label])
                          headings)
        result-rows (map-indexed
                     (fn [index comparison]
                       (into [:tr {:key (str "comparison-" index)}]
                             (map (fn [[cell-index value]]
                                    [:td {:key (str "cell-" index "-" cell-index)
                                          :style {:padding "7px"
                                                  :borderBottom "1px solid #334155"
                                                  :fontFamily (when (zero? cell-index)
                                                                "monospace")}}
                                     (str value)])
                                  (map-indexed vector
                                               (comparison-row participants comparison)))))
                     comparisons)]
    [:section
     [:h2 title]
     [:p summary]
     [:dl {:style {:display "grid"
                   :grid-template-columns "minmax(120px, 170px) 1fr"
                   :gap "5px 12px" :font-size "0.85em"}}
      (mapcat (fn [[label value]]
                [[:dt {:style {:color "#94a3b8"}} label]
                 [:dd {:style {:margin 0 :color "#e2e8f0"}} (str value)]])
              parameters)]
     [:p {:style {:color "#cbd5e1"}}
      "Progression: opening scenario → supplied claim order → model allocation → accounting checks. "
      "Intermediate EVM events are not simulated or observed by this model."]
     [:div {:style {:overflowX "auto"}}
      [:table {:style {:width "100%" :borderCollapse "collapse" :fontSize "0.82em"}}
       (into [:thead] [(into [:tr] header-cells)])
       (into [:tbody] result-rows)]]
     [:p {:style {:color "#cbd5e1"}}
      (str "Baseline policy: " baseline-policy
           ". Alternative policy: " alternative-policy
           ". Each row changes only the order supplied to the first-come-first-served model; "
           "the protected allocation is recomputed from the same request.")]
     [:h3 "Invariant checks"]
     (into [:ul]
           (map (fn [[check passed?]]
                  [:li {:style {:color (if passed? "#86efac" "#fca5a5")}}
                   (str (name check) ": " (if passed? "pass" "fail"))])
                checks))
     [:h3 "Order-sensitive counterexamples"]
     (into [:ul]
           (map (fn [{:keys [owner order baseline-payment alternative-payment delta]}]
                  [:li (str (str/capitalize (name owner)) ": order "
                           (str/join " → " (map name order))
                           " pays " baseline-payment " under FCFS versus "
                           alternative-payment " pro-rata (delta " delta ").")])
                counterexamples))
     [:h3 "Reproduce this result"]
     [:pre {:style {:whiteSpace "pre-wrap" :background "#0f172a"
                    :padding "12px" :borderRadius "5px"}}
      reproduction]
     [:h3 "Scope and limitations"]
     (into [:ul] (map (fn [limitation] [:li limitation]) limitations))]))
