(ns prf.notebooks.visual.cytoscape
  "Read-only adapters and interactive Cytoscape evidence exploration."
  (:require [clojure.set :as set]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.visual.theme :as theme]))

(def ^:private supported-statuses
  #{:declared :observed :verified :passed :failed :unknown :not-established
    :not-run :unavailable :illustrative})

(defn graph-elements
  "Validate a graph projection and preserve actual node/edge semantics.

  Relationships are never rewritten as generic verification links. A declared
  edge remains declared, and evidence references do not promote its status."
  [{:keys [nodes edges]}]
  (when-not (and (vector? nodes) (vector? edges))
    (throw (ex-info "Relationship graph needs node and edge vectors" {})))
  (let [ids (mapv :id nodes)
        known (set ids)]
    (when-not (and (seq nodes) (every? some? ids)
                   (= (count ids) (count (distinct ids))))
      (throw (ex-info "Relationship graph node identities must be present and unique" {})))
    (doseq [{:keys [id source target relation status]} edges]
      (when-not (and id (contains? known source) (contains? known target) relation)
        (throw (ex-info "Relationship edge needs identity, valid endpoints and meaning"
                        {:edge id :source source :target target :relation relation})))
      (when (and status (not (contains? supported-statuses status)))
        (throw (ex-info "Relationship graph has an unsupported evidence status"
                        {:edge id :status status}))))
    {:nodes
     (mapv (fn [{:keys [id label type identity definition status evidence evidence-href]}]
             (when (and status (not (contains? supported-statuses status)))
               (throw (ex-info "Relationship graph has an unsupported node status"
                               {:node id :status status})))
             {:group "nodes"
              :data {:id (str id) :label (str label) :type (name (or type :unspecified))
                     :identity (or identity (str id))
                     :definition (or definition "Definition not recorded")
                     :status (name (or status :unknown))
                     :evidence (or evidence "Not recorded")
                     :evidence-href evidence-href}})
           nodes)
     :edges
     (mapv (fn [{:keys [id source target relation status evidence evidence-href]}]
             {:group "edges"
              :data {:id (str id) :source (str source) :target (str target)
                     :relation (str relation)
                     :status (name (or status :unknown))
                     :evidence (or evidence "Not recorded")
                     :evidence-href evidence-href}})
           edges)}))

(defn- distinct-values [items key]
  (->> items (map key) (remove nil?) distinct (map name) sort vec))

(def ^:private graph-viewer
  {:transform-fn clerk/mark-presented
   :render-fn
   '(fn [data]
      [nextjournal.clerk.render/with-d3-require
       {:package ["cytoscape@3.30.4/dist/cytoscape.umd.js"]}
       (fn [cytoscape-module]
         (let [cytoscape (or (.-default cytoscape-module) cytoscape-module)
               !cy (reagent.core/atom nil)
               !selected (reagent.core/atom nil)
               !node-filter (reagent.core/atom "all")
               !edge-filter (reagent.core/atom "all")
               !observer (reagent.core/atom nil)
               !data-signature (reagent.core/atom nil)
               apply-filters (fn []
                               (when-let [cy @!cy]
                                 (.forEach (.nodes cy)
                                   (fn [node]
                                     (let [node-type (.data node "type")]
                                       (.style node "display"
                                               (if (or (= "all" @!node-filter)
                                                       (= @!node-filter node-type))
                                                 "element" "none")))))
                                 (.forEach (.edges cy)
                                   (fn [edge]
                                     (let [source (.getElementById cy (.data edge "source"))
                                           target (.getElementById cy (.data edge "target"))
                                           relation (.data edge "relation")
                                           endpoints-visible? (and (.visible source)
                                                                   (.visible target))]
                                       (.style edge "display"
                                               (if (and endpoints-visible?
                                                        (or (= "all" @!edge-filter)
                                                            (= @!edge-filter relation)))
                                                 "element" "none")))))))
               ref-fn (fn [element]
                        (if element
                          (let [root (.closest element ".prf-visual")
                                computed (js/window.getComputedStyle root)
                                ink (.. computed (getPropertyValue "--prf-ink") trim)
                                bg (.. computed (getPropertyValue "--prf-bg") trim)
                                raised (.. computed (getPropertyValue "--prf-bg-raised") trim)
                                line (.. computed (getPropertyValue "--prf-line") trim)
                                ink (if (seq ink) ink "#1f2937")
                                bg (if (seq bg) bg "#ffffff")
                                raised (if (seq raised) raised "#f5f5f5")
                                line (if (seq line) line "#94a3b8")
                                cy (cytoscape
                                    (clj->js
                                     {:container element
                                      :elements (concat (:nodes data) (:edges data))
                                      :minZoom 0.25 :maxZoom 3 :wheelSensitivity 0.25
                                      :layout {:name "breadthfirst" :directed true
                                               :padding 24 :spacingFactor 1.2}
                                      :style [{:selector "node"
                                               :style {:label "data(label)"
                                                       :text-wrap "wrap" :text-max-width 120
                                                       :font-size 11 :color ink
                                                       :text-valign "center" :text-halign "center"
                                                       :width 142 :height 62
                                                       :background-color raised
                                                       :border-width 2
                                                       :border-color line
                                                       :shape "round-rectangle"}}
                                              {:selector "node[status = 'verified'], node[status = 'passed']"
                                               :style {:border-color "#39b982"}}
                                              {:selector "node[status = 'failed']"
                                               :style {:border-color "#ef6868"}}
                                              {:selector "node[status = 'unknown'], node[status = 'not-established']"
                                               :style {:border-style "dashed"}}
                                              {:selector "edge"
                                               :style {:label "data(relation)"
                                                       :font-size 9 :color ink
                                                       :curve-style "bezier"
                                                       :target-arrow-shape "triangle"
                                                       :target-arrow-color line
                                                       :line-color line
                                                       :text-background-color bg
                                                       :text-background-opacity 1
                                                       :text-background-padding 2}}
                                              {:selector ".faded"
                                               :style {:opacity 0.13}}
                                              {:selector ".hidden"
                                               :style {:display "none"}}]}))]
                            (.on cy "tap" "node"
                                 (fn [event]
                                   (let [node (.-target event)]
                                     (reset! !selected (js->clj (.data node)
                                                               :keywordize-keys true)))))

                            (.on cy "tap" "edge"
                                 (fn [event]
                                   (let [edge (.-target event)
                                         edge-data (js->clj (.data edge) :keywordize-keys true)]
                                     (reset! !selected
                                             (assoc edge-data
                                                    :label (:relation edge-data)
                                                    :definition (str "Relationship from " (:source edge-data)
                                                                     " to " (:target edge-data)))))))
                            (reset! !cy cy)
                            (when (exists? js/ResizeObserver)
                              (let [observer (js/ResizeObserver. (fn [_] (.resize cy)))]
                                (.observe observer element)
                                (reset! !observer observer))))
                          (do
                            (when @!observer (.disconnect @!observer))
                            (when @!cy (.destroy @!cy))
                            (reset! !observer nil)
                            (reset! !cy nil))))]
           (fn [data]
             (let [signature (pr-str (:nodes data) (:edges data))]
             (js/setTimeout
              (fn [] (when (and @!cy (not= @!data-signature signature))
                       (reset! !data-signature signature)
                       (.json @!cy (clj->js {:elements (concat (:nodes data) (:edges data))}))
                       (.run (.layout @!cy (clj->js {:name "breadthfirst" :directed true
                                                     :padding 24 :spacingFactor 1.2})))
                       (apply-filters)))
              0)
             (theme/frame
              :auto
              [:div
               [:div.prf-grid.prf-grid-2
                [:label.prf-caption "Filter node type"
                 [:select.prf-select
                  {:value @!node-filter
                   :on-change (fn [event]
                                (reset! !node-filter (.. event -target -value))
                                (js/setTimeout apply-filters 0))}
                  (into [[:option {:value "all"} "All node types"]]
                        (map (fn [type] [:option {:key type :value type} type])
                             (:node-types data)))]]
                [:label.prf-caption "Filter relationship type"
                 [:select.prf-select
                  {:value @!edge-filter
                   :on-change (fn [event]
                                (reset! !edge-filter (.. event -target -value))
                                (js/setTimeout apply-filters 0))}
                  (into [[:option {:value "all"} "All relationships"]]
                        (map (fn [type] [:option {:key type :value type} type])
                             (:edge-types data)))]]]
               [:div {:class "prf-graph" :role "application"
                      :aria-label "Interactive relationship graph. Use pointer to pan, wheel to zoom, click a node to inspect."
                      :ref ref-fn}]
               [:div {:style {:display "flex" :gap "8px" :margin-top "8px"}}
                [:button.prf-button
                 {:on-click (fn [_]
                              (when-let [cy @!cy]
                                (.removeClass (.elements cy) "faded"))
                              (reset! !selected nil))}
                 "Show full graph"]
                (when @!selected
                  [:button.prf-button
                   {:on-click (fn [_]
                                (when-let [cy @!cy]
                                  (let [node (.getElementById cy (:id @!selected))]
                                    (.addClass (.elements cy) "faded")
                                    (.removeClass (.closedNeighborhood node) "faded")
                                    (.center cy node))))}
                    "Explore neighbourhood"]) ]
               (when @!selected
                 [:section.prf-card {:aria-live "polite"}
                  [:h3 (:label @!selected)]
                  [:p (:definition @!selected)]
                  [:dl
                   (for [field [:identity :type :status :evidence]
                         :when (get @!selected field)]
                     ^{:key (name field)}
                     [:div [:dt.prf-card-title (name field)]
                      [:dd (if (and (= :evidence field) (:evidence-href @!selected))
                             [:a {:href (:evidence-href @!selected)}
                              (str (get @!selected field))]
                             (str (get @!selected field))) ]])]])])))))])})

(defn relationship-graph [graph]
  (let [{:keys [nodes edges]} (graph-elements graph)
        node-types (distinct-values nodes #(get-in % [:data :type]))
        edge-types (distinct-values edges #(get-in % [:data :relation]))]
    (clerk/with-viewer graph-viewer
      {:nodes nodes :edges edges :node-types node-types :edge-types edge-types})))
