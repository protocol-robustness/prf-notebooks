(ns prf.notebooks.visual.components
  "Small presentation components shared by PRF research notebooks."
  (:require [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.visual.theme :as theme]))

(defn application-header [{:keys [eyebrow title summary status]}]
  [:header.prf-hero
   [:div.prf-eyebrow eyebrow]
   [:h1 title]
   [:p.prf-lede summary]
   (when status [:span.prf-pill status])])

(defn metric-card [{:keys [label value unit detail]}]
  [:article.prf-card
   [:div.prf-card-title label]
   [:div.prf-metric (str value (when unit (str " " unit)))]
   (when detail [:div.prf-caption detail])])

(defn status-indicator [{:keys [status label detail]}]
  (let [status (cond (true? status) :pass
                     (false? status) :fail
                     (keyword? status) status
                     :else :unknown)
        status-name (name status)
        color (case status
                (:pass :verified :completed :observed) "#22c55e"
                (:fail :failed :rejected) "#ef4444"
                (:unknown :not-run :not-established :unavailable) "#f59e0b"
                "#94a3b8")]
    [:div {:class "prf-status" :data-status status-name}
     [:span.prf-pill {:style {:border-color color :color color}}
      (or label (-> status-name (str/replace #"-" " ") str/upper-case))]
     (when detail [:span.prf-caption detail])]))

(defn data-table
  "Render exact table values. Nil/missing values stay explicitly unavailable."
  [{:keys [columns rows]}]
  [:div.prf-table-wrap
   [:table.prf-table
    [:thead [:tr (map (fn [{:keys [id label]}]
                        [:th {:key (name id) :scope "col"} label]) columns)]]
    [:tbody
     (map-indexed
      (fn [row-index row]
        [:tr {:key (str "row-" row-index)}
         (map (fn [{:keys [id]}]
                (let [value (get row id ::missing)]
                  [:td {:key (name id)}
                   (if (or (= ::missing value) (nil? value))
                     [:span {:data-value-status "unavailable"} "Not recorded"]
                     (str value))]))
              columns)])
      rows)]]])

(def ^:private tabs-viewer
  {:transform-fn clerk/mark-presented
   :render-fn
   '(fn [data]
      (let [panes (:panes data)
            !active (reagent.core/atom (or (:selected data) (:id (first panes))))]
        (fn [data]
          (let [panes (:panes data)
                active (or (some #(when (= @!active (:id %)) %) panes)
                           (first panes))]
            [:div
             [:div.prf-tabs {:role "tablist"}
              (for [{:keys [id label]} panes]
                ^{:key (name id)}
                [:button.prf-button.prf-tab
                 {:role "tab" :aria-selected (= id (:id active))
                  :aria-controls (str "prf-tab-panel-" (name id))
                  :on-click (fn [_] (reset! !active id))}
                 label])]
             [:section {:id (str "prf-tab-panel-" (name (:id active)))
                        :role "tabpanel" :aria-label (:label active)}
              (:content active)]]))))})

(defn tabs
  "Interactive local-state tabs; each pane is retained presentation content."
  ([panes] (tabs panes nil))
  ([panes selected]
   (clerk/with-viewer tabs-viewer {:panes (vec panes) :selected selected})))

(def ^:private scenario-viewer
  {:transform-fn clerk/mark-presented
   :render-fn
   '(fn [data]
      (let [scenarios (:scenarios data)
            !selected (reagent.core/atom (or (:selected data) (:id (first scenarios))))]
        (fn [data]
          (let [scenarios (:scenarios data)
                selected (or (some #(when (= @!selected (:id %)) %) scenarios)
                             (first scenarios))]
            [:div.prf-scenario-selector
             [:label.prf-card-title {:for "prf-scenario-select"} (:label data)]
             [:select.prf-select
              {:id "prf-scenario-select" :value (name (:id selected))
               :on-change (fn [event]
                            (reset! !selected (keyword (.. event -target -value))))}
              (for [{:keys [id label]} scenarios]
                ^{:key (name id)} [:option {:value (name id)} label])]
             [:div.prf-scenario-content (:content selected)]]))))})

(defn scenario-selector
  "Choose among retained presentation scenarios; it does not run a simulation."
  [{:keys [label scenarios selected]}]
  (clerk/with-viewer scenario-viewer
    {:label label :scenarios (vec scenarios) :selected selected}))

(defn progression-controls [{:keys [steps selected on-select]}]
  [:nav.prf-progression-controls {:aria-label "Progression step selector"}
   (map-indexed
    (fn [index step]
      [:button.prf-button
       {:key (str "step-" index)
        :aria-current (when (= index selected) "step")
        :on-click (when on-select #(on-select index))}
       (str (inc index) ". " (:title step))])
    steps)])

(defn policy-panel [{:keys [title assumptions]}]
  [:section.prf-card
   [:h3 title]
   [:ul (map-indexed (fn [i assumption]
                       [:li {:key (str "assumption-" i)} assumption]) assumptions)]])

(defn evidence-drawer [{:keys [title artifacts]}]
  [:details.prf-detail
   [:summary (or title "Inspect supporting evidence")]
   [:ul (map-indexed
         (fn [i {:keys [label href status identity]}]
           [:li {:key (str "evidence-" i)}
            (when status (status-indicator {:status status}))
            (if href [:a {:href href} label] label)
            (when identity [:code identity])])
         artifacts)]])

(defn provenance-footer [{:keys [source-revision run-root reproduction]}]
  [:footer.prf-provenance.prf-caption
   [:div "Source revision: " (or source-revision "Not recorded")]
   [:div "Run root: " (or run-root "Not recorded")]
   (when reproduction [:pre reproduction])])
