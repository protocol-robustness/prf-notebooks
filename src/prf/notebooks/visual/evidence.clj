(ns prf.notebooks.visual.evidence
  "Inspect canonical artifacts and observed concept/invariant coverage."
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [prf.notebooks.visual.components :as components]
            [prf.notebooks.visual.theme :as theme]))

(def ^:private coverage-results
  #{:pass :fail :counterexample :not-run :unknown :not-established :unavailable})

(defn coverage-data
  "Validate SIM-R06 observed coverage records without inferring evaluation."
  [coverage]
  (let [invalid (keep-indexed
                 (fn [index {:keys [concept result declared? exercised?]}]
                   (when-not (and concept (contains? coverage-results result)
                                  (boolean? declared?) (boolean? exercised?))
                     {:index index :concept concept :result result
                      :declared? declared? :exercised? exercised?}))
                 coverage)]
    (when-not (and (vector? coverage) (seq coverage) (empty? invalid))
      (throw (ex-info "Coverage data must contain explicit observed evaluation status"
                      {:invalid-records (vec invalid)})))
    (mapv (fn [record]
            (if (and (:declared? record) (not (:exercised? record))
                     (= :pass (:result record)))
              (throw (ex-info "Declared coverage cannot be represented as an evaluated pass"
                              {:concept (:concept record)}))
              record))
          coverage)))

(defn coverage-matrix
  "Render observed concept coverage; declared-but-not-run remains not run."
  [coverage]
  (let [rows (coverage-data coverage)]
    (theme/frame
     :auto
     [:section.prf-card
      [:h2 "Concept and invariant coverage"]
      [:p.prf-caption "Results are taken from observed evaluation records. Manifest declarations alone do not count as exercised coverage."]
      (components/data-table
       {:columns [{:id :concept :label "Concept"} {:id :declared? :label "Declared"}
                  {:id :exercised? :label "Exercised"} {:id :result :label "Observed result"}
                  {:id :evidence :label "Evidence"}]
        :rows (mapv (fn [{:keys [concept declared? exercised? result evidence]}]
                      {:concept concept :declared? (if declared? "Yes" "No")
                       :exercised? (if exercised? "Yes" "No")
                       :result (name result) :evidence (or evidence "Not recorded")}) rows)})])))

(defn artifact-inspector
  "Render an artifact's exact serialized content with its identity and status."
  [{:keys [identity title status media-type content href]}]
  (when-not (and identity (string? content))
    (throw (ex-info "Artifact inspector requires canonical identity and content"
                    {:identity identity :content-type (type content)})))
  (theme/frame
   :auto
   [:section.prf-card
    [:header.prf-grid.prf-grid-2
     [:div [:div.prf-eyebrow (or media-type "canonical artifact")]
      [:h2 (or title (str identity))]]
     (components/status-indicator {:status (or status :unknown)})]
    [:p.prf-caption [:code (str identity)]]
    [:pre {:style {:max-height "32rem" :overflow "auto" :white-space "pre-wrap"
                   :overflow-wrap "anywhere" :background "var(--prf-bg)"
                   :padding "14px" :border-radius "10px"}}
     content]
    (when href [:a {:href href} "Open canonical artifact"])]))
