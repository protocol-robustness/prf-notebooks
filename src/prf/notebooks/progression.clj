(ns prf.notebooks.progression
  "Read-only rendering for existing programme and qualification evidence."
  (:require [clojure.set :as set]
            [clojure.string :as str]))

(def ^:private status-presentation
  {:completed {:accent "#22c55e" :text "#86efac"}
   :rejected {:accent "#f87171" :text "#fecaca"}
   :blocked {:accent "#f59e0b" :text "#fcd34d"}
   :failed {:accent "#dc2626" :text "#fca5a5"}
   :not-executed {:accent "#64748b" :text "#cbd5e1"}
   :not-implemented {:accent "#475569" :text "#cbd5e1"}
   :not-established {:accent "#d89b28" :text "#fde68a"}})

(def ^:private supported-statuses (set (keys status-presentation)))

(def ^:private required-stage-fields
  #{:id :title :purpose :depends-on :inputs :source :outcome :checks
    :evidence :status :status-reason :runtime :authority})

(defn validate-stages!
  "Reject incomplete, duplicate, or unknown-status presentation projections."
  [stages]
  (let [ids (mapv :id stages)
        invalid (keep-indexed
                 (fn [index stage]
                   (let [missing (set/difference required-stage-fields
                                                  (set (keys stage)))]
                     (when (or (seq missing)
                               (not (contains? supported-statuses (:status stage))))
                       {:index index
                        :missing-fields missing
                        :status (:status stage)})))
                 stages)]
    (when-not (and (vector? stages)
                   (seq stages)
                   (= (count ids) (count (distinct ids)))
                   (empty? invalid))
      (throw (ex-info "Programme progression projection is incomplete or invalid"
                      {:duplicate-ids (when (vector? stages)
                                       (->> ids frequencies
                                            (keep (fn [[id count]]
                                                    (when (> count 1) id)))
                                            vec))
                       :invalid-stages (vec invalid)})))
    stages))

(defn- value-text [value]
  (cond
    (keyword? value) (name value)
    (sequential? value) (str/join ", " (map value-text value))
    (nil? value) "Not recorded"
    :else (str value)))

(defn render
  "Render a read-only projection of existing programme stages and evidence."
  [stages]
  (validate-stages! stages)
  (into [:ol {:style {:list-style "none" :padding 0 :margin "18px 0"
                      :display "grid" :gap "12px"}}]
        (map (fn [{:keys [id title purpose depends-on inputs source outcome checks
                          evidence status status-reason runtime authority]}]
               (let [{:keys [accent text]} (get status-presentation status)]
               [:li {:key (name id)
                     :data-status (name status)
                     :style {:background "#0f172a" :border "1px solid #334155"
                             :border-left (str "4px solid " accent)
                             :border-radius "6px" :padding "14px"}}
                [:div {:style {:display "flex" :gap "12px" :align-items "baseline"
                               :flex-wrap "wrap"}}
                 [:strong {:style {:color "#f8fafc"}} title]
                 [:span {:style {:font-family "monospace" :font-size "0.75em"
                                 :color text}}
                  (str/upper-case (name status))]]
                [:p {:style {:color "#cbd5e1" :margin "8px 0"}} purpose]
                [:dl {:style {:display "grid"
                              :grid-template-columns "minmax(110px, 150px) 1fr"
                              :gap "5px 12px" :font-size "0.82em" :margin 0}}
                 (mapcat (fn [[label value]]
                           [[:dt {:style {:color "#94a3b8"}} label]
                            [:dd {:style {:color "#e2e8f0" :margin 0
                                          :overflow-wrap "anywhere"}}
                             (value-text value)]])
                         [["Depends on" depends-on]
                          ["Inputs" inputs]
                          ["Execution / artifact" source]
                          ["Result" outcome]
                          ["Checks" checks]
                          ["Evidence" evidence]
                          ["Status detail" status-reason]
                          ["Runtime" runtime]
                          ["Authority boundary" authority]])]]))
             stages)))
