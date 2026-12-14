(ns prf.notebooks.visual.echarts
  "Read-only adapters and Clerk viewers for ECharts-based PRF visualizations."
  (:require [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.visual.theme :as theme]))

(defn- require-keys! [value keys label]
  (let [missing (remove #(contains? value %) keys)]
    (when (seq missing)
      (throw (ex-info (str label " is missing required fields")
                      {:missing (vec missing)})))
    value))

(defn- chart-number [value]
  (try
    (double (bigdec (str value)))
    (catch Exception _
      (throw (ex-info "ECharts coordinates require a decimal numeric amount"
                      {:value value})))))

(defn economic-flow-options
  "Adapt exact single-asset capital movements to a Sankey option.

  Inputs retain exact amount text and evidence metadata in each edge. The
  numeric `:value` is only a chart coordinate; callers must publish an exact
  value table beside the chart. Different assets cannot share one Sankey."
  [{:keys [nodes links unit evidence-root]}]
  (when-not (and (vector? nodes) (seq nodes) (vector? links) (seq links) unit)
    (throw (ex-info "Economic flow needs nodes, links and an explicit unit" {})))
  (let [node-ids (mapv :id nodes)
        node-assets (set (keep :asset nodes))
        link-assets (set (keep :asset links))
        assets (into node-assets link-assets)
        known (set node-ids)]
    (when-not (and (every? some? node-ids) (= (count node-ids) (count (distinct node-ids))))
      (throw (ex-info "Economic flow node identities must be present and unique" {})))
    (when (> (count assets) 1)
      (throw (ex-info "Economic flow cannot aggregate different assets without conversion basis"
                      {:assets assets})))
    (doseq [link links]
      (require-keys! link [:source :target :amount :classification :asset] "Economic flow link")
      (when-not (and (contains? known (:source link)) (contains? known (:target link)))
        (throw (ex-info "Economic flow link refers to an unknown node"
                        {:link (select-keys link [:source :target])}))))
    {:aria-label (str "Capital flow in " unit)
     :unit unit
     :evidence-root evidence-root
     :nodes (mapv (fn [{:keys [id label kind amount asset evidence]}]
                    (cond-> {:name (str label)
                             :id (str id)
                             :itemStyle {:color (case kind
                                                 :restricted "#e7a63c"
                                                 :participant "#51c8b2"
                                                 "#6689e8")}}
                      amount (assoc :exact-amount (str amount))
                      asset (assoc :asset (str asset))
                      evidence (assoc :evidence evidence)))
                  nodes)
     :links (mapv (fn [{:keys [source target amount classification asset policy
                               operation evidence]}]
                    {:source (str source)
                     :target (str target)
                     :value (chart-number amount)
                     :exact-amount (str amount)
                     :classification (if (keyword? classification) (name classification) (str classification))
                     :asset (if (keyword? asset) (name asset) (str asset))
                     :policy (or policy "Not recorded")
                     :operation (or operation "Not recorded")
                     :evidence (or evidence evidence-root "Not recorded")})
                  links)}))

(defn sankey-options [{:keys [nodes links unit]}]
  {:tooltip {:trigger "item" :triggerOn "mousemove"}
   :series [{:type "sankey"
             :data nodes
             :links links
             :left "4%" :right "20%" :top "6%" :bottom "6%"
             :nodeAlign "justify"
             :layoutIterations 32
             :emphasis {:focus "adjacency"}
             :lineStyle {:color "gradient" :curveness 0.5}
             :label {:fontSize 12}
             :unit (str unit)}]})

(defn comparison-options
  "Build a paired bar chart from an already-computed comparison projection.
  Nil values remain absent; exact source values remain in each datum for the
  detail inspector and accompanying text table."
  [{:keys [participants baseline candidate baseline-label candidate-label unit measure-status]}]
  (when-not (and (vector? participants) (seq participants) (map? baseline) (map? candidate))
    (throw (ex-info "Comparison chart needs participants and both outcome maps" {})))
  (let [series-data (fn [values key]
     (mapv (fn [participant]
             (let [value (get values participant)
                   comparable? (not= :non-comparable (get measure-status participant))]
               (if (and comparable? (some? value))
                 {:name (name participant) :participant (name participant)
                  :unit (str unit) :value (chart-number value)
                  :exact-value (str value)}
                 {:name (name participant) :participant (name participant)
                  :unit (str unit) :value "-"
                  :exact-value (if comparable? "Not recorded" "Non-comparable")
                  :value-status (if comparable? "unavailable" "non-comparable")})))
           participants))]
    {:tooltip {:trigger "axis" :axisPointer {:type "shadow"}}
     :legend {:data [baseline-label candidate-label]}
     :xAxis {:type "value" :name (str unit)}
     :yAxis {:type "category" :data (mapv name participants)}
     :series [{:name baseline-label :type "bar" :data (series-data baseline :baseline)}
              {:name candidate-label :type "bar" :data (series-data candidate :candidate)}]}))

(defn heatmap-options
  "Adapt retained bounded-experiment cases for display without a robustness claim."
  [{:keys [x-label y-label cases]}]
  (when-not (and (vector? cases) (seq cases))
    (throw (ex-info "Heatmap requires retained experiment cases" {})))
  (let [xs (vec (distinct (map :x cases)))
        ys (vec (distinct (map :y cases)))
        x-labels (mapv #(if (keyword? %) (name %) (str %)) xs)
        y-labels (mapv #(if (keyword? %) (name %) (str %)) ys)]
    {:tooltip {:position "top"}
     :grid {:height "60%" :top "10%"}
     :xAxis {:type "category" :name x-label :data x-labels :splitArea {:show true}}
     :yAxis {:type "category" :name y-label :data y-labels :splitArea {:show true}}
     :visualMap {:min (apply min (map #(chart-number (:value %)) cases))
                 :max (apply max (map #(chart-number (:value %)) cases))
                 :calculable false :orient "horizontal" :left "center" :bottom "2%"}
     :series [{:type "heatmap"
               :data (mapv (fn [{:keys [x y value case-id counterexample evidence]}]
                             {:value [(.indexOf xs x) (.indexOf ys y) (chart-number value)]
                              :exact-value (str value)
                              :case-id (or case-id "Not recorded")
                              :counterexample (or counterexample "Not observed")
                              :evidence (or evidence "Not recorded")})
                           cases)
               :label {:show true}
               :emphasis {:itemStyle {:shadowBlur 10 :shadowColor "rgba(0,0,0,.35)"}}}] }))

(def ^:private echarts-viewer
  {:transform-fn clerk/mark-presented
   :render-fn
   '(fn [data]
      [nextjournal.clerk.render/with-d3-require
       {:package ["echarts@5.5.1/dist/echarts.min.js"]}
       (fn [echarts-module]
         (let [echarts (or (.-default echarts-module) echarts-module)
               !chart (reagent.core/atom nil)
               !observer (reagent.core/atom nil)
               !window-handler (reagent.core/atom nil)
               !selected (reagent.core/atom nil)
               themed-options (fn [element options]
                                (let [root (.closest element ".prf-visual")
                                      ink (.. js/window (getComputedStyle root)
                                              (getPropertyValue "--prf-ink") trim)
                                      ink (if (seq ink) ink "#1f2937")]
                                  (-> options
                                      (assoc :textStyle {:color ink})
                                      (update :series
                                              (fn [series]
                                                (mapv (fn [item]
                                                        (cond-> item
                                                          (:label item)
                                                          (assoc-in [:label :color] ink)))
                                                      series))))))
               ref-fn (fn [element]
                        (if element
                          (let [instance (.init echarts element)
                                observer (when (exists? js/ResizeObserver)
                                           (js/ResizeObserver. (fn [_] (.resize instance))))
                                resize-handler (fn [] (.resize instance))]
                            (.setOption instance
                                        (clj->js (themed-options element (:options data))))
                            (.on instance "click"
                                 (fn [event]
                                   (when-let [item (.-data event)]
                                     (reset! !selected
                                             (js->clj item :keywordize-keys true)))))
                            (when observer (.observe observer element))
                            (when-not observer
                              (.addEventListener js/window "resize" resize-handler)
                              (reset! !window-handler resize-handler))
                            (reset! !chart instance)
                            (reset! !observer observer))
                          (do
                            (when @!observer (.disconnect @!observer))
                            (when @!window-handler
                              (.removeEventListener js/window "resize" @!window-handler))
                            (when @!chart (.dispose @!chart))
                            (reset! !observer nil)
                            (reset! !window-handler nil)
                            (reset! !chart nil))))]
           (fn [data]
             (js/setTimeout
              (fn [] (when @!chart
                       (.setOption @!chart
                                   (clj->js (themed-options
                                             (.getDom @!chart) (:options data))) true)))
              0)
             (theme/frame
              :auto
              [:div
               [:div {:class "prf-chart" :role "img"
                      :aria-label (:aria-label data)
                      :style {:height (str (or (:height data) 340) "px")}
                      :ref ref-fn}]
               (when @!selected
                 [:dl.prf-card {:aria-live "polite"}
                  (for [[field value] @!selected
                        :when (contains? #{:exact-amount :exact-value :classification
                                           :asset :policy :operation :evidence :case-id
                                           :counterexample} field)]
                    ^{:key (name field)}
                    [:div
                     [:dt.prf-card-title (name field)]
                     [:dd (str value)]])])]))))])})


(defn chart
  "Render chart options as an interactive ECharts instance with click inspection."
  ([options] (chart options {}))
  ([options {:keys [height aria-label]}]
   (clerk/with-viewer echarts-viewer
     {:options options :height height :aria-label aria-label})))

(defn economic-flow [{:keys [unit] :as data}]
  (let [projection (economic-flow-options data)]
    (chart (sankey-options (assoc projection :unit unit))
           {:height 390 :aria-label (:aria-label projection)})))
