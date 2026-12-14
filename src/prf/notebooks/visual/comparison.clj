(ns prf.notebooks.visual.comparison
  "Presentation adapters for existing comparative and adversarial results."
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.visual.components :as components]
            [prf.notebooks.visual.echarts :as echarts]
            [prf.notebooks.visual.theme :as theme]))

(def ^:private required-comparison-fields
  #{:baseline :candidate :differences :participants :baseline-identity
    :candidate-identity :scope :unit :policies :invariants :first-divergence
    :evidence})

(defn comparison-data
  "Validate and retain existing outcome results for comparison presentation.

  The adapter does not recompute differences. Missing and non-comparable values
  remain tagged instead of being coerced to zero."
  [{:keys [baseline candidate differences participants comparable? measure-status]
    :as projection}]
  (let [missing (set/difference required-comparison-fields (set (keys projection)))
        invalid-participants (remove (fn [p]
                                       (and (contains? baseline p)
                                            (contains? candidate p)
                                            (contains? differences p)))
                                     participants)]
    (when-not (and (empty? missing) (vector? participants) (seq participants)
                   (map? baseline) (map? candidate) (map? differences)
                   (empty? invalid-participants) (boolean? comparable?))
      (throw (ex-info "Comparison projection is incomplete or inconsistent"
                      {:missing-fields missing
                       :invalid-participants (vec invalid-participants)})))
    (assoc projection
           :measure-status (or measure-status
                               (into {} (map (fn [participant]
                                               [participant (if comparable? :comparable :non-comparable)])
                                             participants))))))

(defn outcome-rows [{:keys [participants baseline candidate differences measure-status]}]
  (mapv (fn [participant]
          {:participant participant
           :baseline (get baseline participant)
           :candidate (get candidate participant)
           :difference (get differences participant)
           :status (get measure-status participant :unknown)})
        participants))

(defn outcome-comparison
  "Render comparison outputs without deriving outcome values or differences."
  [projection]
  (let [{:keys [baseline candidate differences participants baseline-identity
                candidate-identity scope unit policies invariants first-divergence
                evidence comparable? title measure-status]} (comparison-data projection)
        rows (outcome-rows projection)
        chart-options (echarts/comparison-options
                       {:participants participants :baseline baseline :candidate candidate
                        :baseline-label baseline-identity :candidate-label candidate-identity
                        :unit unit :measure-status measure-status})]
    (theme/frame
     :auto
     [:div
      (when title [:h2 title])
      [:p.prf-caption (str "Scope: " scope " · unit: " unit
                           " · " (if comparable? "comparable measures" "non-comparable measures"))]
      (echarts/chart chart-options {:height (+ 160 (* 48 (count participants)))
                                   :aria-label "Baseline and candidate participant outcomes"})
      (components/data-table
       {:columns [{:id :participant :label "Participant"}
                  {:id :baseline :label baseline-identity}
                  {:id :candidate :label candidate-identity}
                  {:id :difference :label "Exact difference"}
                  {:id :status :label "Comparability"}]
        :rows rows})
      [:div.prf-grid.prf-grid-2
       (components/policy-panel {:title "Policies"
                                 :assumptions (mapv (fn [[k v]] (str (name k) ": " v)) policies)})
       [:section.prf-card
        [:h3 "Invariant results"]
        (into [:ul] (map (fn [[label result]]
                          [:li (components/status-indicator
                                {:status (or result :unknown) :label (name label)})])
                        invariants))]]
      [:section.prf-card
       [:h3 "First material divergence"]
       (if first-divergence (pr-str first-divergence) "Not recorded")]
      (components/evidence-drawer {:title "Evidence references" :artifacts evidence})])))

(defn strategy-heatmap
  "Render retained bounded experiment cases and their explicit decision model."
  [{:keys [title x-label y-label cases search-scope assumptions seeds counterexamples
           decision-model targeted-outcomes]
    :as experiment}]
  (when-not (and (vector? cases) (seq cases) search-scope (seq assumptions)
                 (map? decision-model)
                 (every? (fn [key]
                           (let [value (get decision-model key)]
                             (and (string? value) (not (str/blank? value)))))
                         [:decision-maker :objective :available-actions
                          :selection-rule :limitations])
                 (vector? targeted-outcomes)
                 (seq targeted-outcomes))
    (throw (ex-info "Adversarial viewer requires cases, scope, assumptions, a decision model and targeted outcomes"
                    {:case-count (count cases) :search-scope search-scope
                     :decision-model decision-model
                     :targeted-outcome-count (count targeted-outcomes)})))
  (let [options (echarts/heatmap-options experiment)]
    (theme/frame
     :auto
     [:section.prf-card
      [:h2 (or title "Bounded adversarial exploration")]
      [:p.prf-caption (str "Declared scope: " search-scope)]
      [:p.prf-caption (str "Observed cases: " (count cases)
                           " · seeds: " (if (seq seeds) (pr-str seeds) "not applicable/not retained"))]
      [:h3 "Decision model"]
      [:dl
       [:dt "Decision-maker"] [:dd (:decision-maker decision-model)]
       [:dt "Objective"] [:dd (:objective decision-model)]
       [:dt "Available actions"] [:dd (:available-actions decision-model)]
       [:dt "Selection rule"] [:dd (:selection-rule decision-model)]
       [:dt "Limitations"] [:dd (:limitations decision-model)]]
      [:h3 "Worst case by target claimant"]
      (components/data-table
       {:columns [{:id :target :label "Target"}
                  {:id :selected-order :label "Selected claim order"}
                  {:id :worst-case-payment :label "FCFS payment"}
                  {:id :protected-payment :label "Protected pro-rata"}
                  {:id :difference-vs-pro-rata :label "Recovery gap"}]
        :rows targeted-outcomes})
      (echarts/chart options {:height 430 :aria-label "Observed bounded adversarial experiment"})
      (components/data-table
       {:columns [{:id :case-id :label "Case"} {:id :x :label x-label}
                  {:id :y :label y-label} {:id :value :label "Exact result"}
                  {:id :counterexample :label "Counterexample"}
                  {:id :evidence :label "Evidence"}]
        :rows (mapv (fn [case]
                      {:case-id (or (:case-id case) "Not recorded")
                       :x (:x case) :y (:y case) :value (:value case)
                       :counterexample (or (:counterexample case) "Not observed")
                       :evidence (or (:evidence case) "Not recorded")}) cases)})
      [:h3 "Assumptions"]
      [:ul (map-indexed (fn [i assumption] [:li {:key (str "assumption-" i)} assumption]) assumptions)]
      [:h3 "Observed counterexamples"]
      (if (seq counterexamples)
        [:ul (map-indexed (fn [i item] [:li {:key (str "counterexample-" i)} (pr-str item)])
                          counterexamples)]
        [:p.prf-note "No counterexample was observed in the retained search scope. This is not proof of robustness."]) ])))
