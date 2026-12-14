(ns prf.notebooks.visual.progression
  "Interactive read-only navigation over retained progression states."
  (:require [clojure.set :as set]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.visual.theme :as theme]))

(def ^:private allowed-statuses
  #{:completed :rejected :failed :blocked :unavailable :not-run
    :not-established :not-implemented :unknown :observed :verified})

(def ^:private required-step-fields
  #{:id :title :status :metrics :operation :actor :policy :checks :evidence})

(defn progression-data
  "Validate retained steps and convert exact values to lossless display text.

  Missing states must be explicit `:unavailable` steps. This adapter never
  synthesizes or interpolates a state between retained records."
  [{:keys [steps selected-step]}]
  (let [steps (vec steps)
        ids (mapv :id steps)
        invalid (keep-indexed
                 (fn [index step]
                   (let [missing (set/difference required-step-fields (set (keys step)))]
                     (when (or (seq missing)
                               (not (contains? allowed-statuses (:status step)))
                               (not (map? (:metrics step))))
                       {:index index :missing missing :status (:status step)})))
                 steps)]
    (when-not (and (seq steps) (= (count ids) (count (distinct ids)))
                   (empty? invalid)
                   (<= 0 (or selected-step 0) (dec (count steps))))
      (throw (ex-info "Progression steps are incomplete or invalid"
                      {:duplicate-ids (->> ids frequencies
                                           (keep (fn [[id n]] (when (> n 1) id))) vec)
                       :invalid-steps (vec invalid)
                       :step-count (count steps)
                       :selected-step selected-step})))
    {:selected-step (or selected-step 0)
     :steps (mapv (fn [step]
                    (let [stringify-map (fn [values]
                                          (when values
                                            (into {} (map (fn [[k v]] [k (str v)]) values))))
                          metrics (into {}
                                        (map (fn [[id metric]]
                                               [id (if (map? metric)
                                                     (cond-> metric
                                                       (contains? metric :value)
                                                       (update :value str))
                                                     {:value (str metric)})])
                                             (:metrics step)))]
                      (assoc step :metrics metrics
                             :before (stringify-map (:before step))
                             :after (stringify-map (:after step)))))
                  steps)}))

(def ^:private progression-viewer
  {:transform-fn clerk/mark-presented
   :render-fn
   '(fn [data]
      (let [!selected (reagent.core/atom (:selected-step data))]
        (fn [data]
          (let [steps (:steps data)
                index (max 0 (min @!selected (dec (count steps))))
                step (nth steps index)
                status (:status step)
                color (case status
                        (:completed :verified :observed) "#22c55e"
                        (:rejected :failed) "#ef4444"
                        (:unavailable :unknown :not-established :not-run) "#f59e0b"
                        "#94a3b8")]
            (theme/frame
             :auto
             [:div
              [:nav.prf-progression-controls {:aria-label "Retained progression states"
                                               :style {:display "flex" :gap "6px" :flex-wrap "wrap"}}
               (for [[step-index item] (map-indexed vector steps)]
                 ^{:key (str (:id item))}
                 [:button.prf-button
                  {:aria-current (when (= index step-index) "step")
                   :on-click (fn [_] (reset! !selected step-index))}
                  (str (inc step-index) ". " (:title item))])]
              [:section.prf-card {:data-status (name status)}
               [:div.prf-grid.prf-grid-2
                [:div [:div.prf-eyebrow (str "Step " (inc index) " of " (count steps))]
                 [:h2 (:title step)]]
                [:div {:style {:text-align "right"}}
                 [:span.prf-pill {:style {:color color :border-color color}}
                  (clojure.string/upper-case (clojure.string/replace (name status) #"-" " "))]]]
               (when (:status-reason step) [:p.prf-caption (:status-reason step)])
               (if (= :unavailable status)
                 [:p.prf-note "This intermediate state is unavailable in the retained evidence. No state has been interpolated."]
                 [:div.prf-grid.prf-grid-3
                  (for [[metric {:keys [value unit]}] (:metrics step)]
                    ^{:key (name metric)}
                    [:article.prf-card
                     [:div.prf-card-title (name metric)]
                     [:div.prf-metric (str value (when unit (str " " unit)))]] )])
               (when (or (:before step) (:after step))
                 [:section.prf-detail
                  [:h3 "Before and after"]
                  [:div.prf-grid.prf-grid-2
                   (for [[label values] [["Before" (:before step)] ["After" (:after step)]]]
                     ^{:key label}
                     [:div.prf-card [:strong label]
                      [:dl (for [[key value] values]
                             ^{:key (name key)} [:div [:dt.prf-card-title (name key)] [:dd value]])]])]])
               [:section.prf-detail
                [:h3 "Operation and policy"]
                [:p (str (or (:operation step) "Action not recorded")
                         " · actor: " (or (:actor step) "Not recorded"))]
                [:p.prf-caption (or (:policy step) "Applicable policy not recorded")]]
               (when (seq (:checks step))
                 [:section.prf-detail [:h3 "Evaluated checks"]
                  [:ul (for [{:keys [label status detail]} (:checks step)]
                         ^{:key label} [:li [:strong label ": "] (name status)
                                        (when detail [:span.prf-caption (str " — " detail)])])]])
               (when (or (= :rejected status) (= :failed status) (:recovery step))
                 [:section.prf-detail [:h3 "Failure and recovery"]
                  [:p (or (:failure step) (:status-reason step) "Failure detail not recorded")]
                  (when-let [recovery (:recovery step)] [:p recovery])])
               (when (seq (:evidence step))
                 [:section.prf-detail [:h3 "Evidence references"]
                  [:ul (for [{:keys [label href status]} (:evidence step)]
                         ^{:key label}
                         [:li (if href [:a {:href href} label] label)
                          (when status [:span.prf-caption (str " · " (name status))])])]])]])))))})

(defn progression
  "Render an interactive step selector over retained economic or assurance data."
  [data]
  (clerk/with-viewer progression-viewer (progression-data data)))
