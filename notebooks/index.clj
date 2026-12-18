^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :hide :result :show}
  :nextjournal.clerk/width :full}
(ns notebooks.index
  #:nextjournal.clerk{:visibility {:code :hide, :result :show}}
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.navigation :as notebook-navigation]))

;; # PRF Research Lab
;;
;; Explore how financial mechanisms can be defined, executed, challenged and
;; independently examined.

(defn- registry-data []
  (let [source-root (-> (io/resource "notebooks/index.clj")
                        io/file .toPath .getParent .getParent)]
    (edn/read-string
     (slurp (.toFile (.resolve source-root "data/notebooks.edn"))))))

(def ^:private primary-paths
  [{:entry-id :pro-rata-programme-progression
    :area "Follow the money · Provably fair pro-rata"
    :question "What happens when there isn't enough money?"}
   {:entry-id :manifest-to-outcome
    :area "Manifest and use-case · Manifests and composition"
    :question "How can we define what an application executes?"}
   {:entry-id :withdrawal-policy-comparison
    :area "Simulation and adversarial modelling"
    :question "What changes when participants act strategically?"}
   {:entry-id :independently-examine-allocation
    :area "Independent research"
    :question "How can we check whether an allocation claim is supported?"}])

(def ^:private audience-paths
  [{:audience "Financial application builders"
    :entry-ids [:manifest-to-outcome :portable-pro-rata-allocation]}
   {:audience "Engineers"
    :entry-ids [:manifest-to-outcome :pro-rata-programme-progression
                :anatomy-of-a-transaction]}
   {:audience "Security researchers"
    :entry-ids [:withdrawal-policy-comparison :independently-examine-allocation]}
   {:audience "Grant reviewers"
    :entry-ids [:manifest-to-outcome :pro-rata-programme-progression]}
   {:audience "Financial institutions"
    :entry-ids [:pro-rata-multi-actor-rounding :anatomy-of-a-transaction]}
   {:audience "External protocol teams"
    :entry-ids [:cross-application-pro-rata-capability
                :portable-pro-rata-allocation]}])

(def ^:private subject-paths
  [{:title "Concepts and application definitions"
    :entry-ids [:concept-configuration :manifest-to-outcome
                :invariant-failures]}
   {:title "Building with portable PRF components"
    :entry-ids [:portable-canonical-package :portable-pro-rata-allocation]}
   {:title "Capital, allocation and accounting"
    :entry-ids [:pro-rata-programme-progression :pro-rata-multi-actor-rounding
                :withdrawal-policy-comparison :anatomy-of-a-transaction]}
   {:title "Transactions and effects"
    :entry-ids [:anatomy-of-a-transaction]}
   {:title "Evidence and independent examination"
    :entry-ids [:independently-examine-allocation :research-resolution
                :cross-application-pro-rata-capability]}
   {:title "Engineering workbenches"
    :entry-ids [:xtdb-overview :telemetry :workbench-v2]}])

(defn- entry-index [registry]
  (into {} (map (juxt :id identity) (:notebooks registry))))

(defn- notebook-href [entry]
  (str "/" (:path entry)))

(defn- registry-status-label [status]
  (case status
    :verified "Registry status: verified"
    :partial "Registry status: partial"
    :experimental "Registry status: experimental"
    :draft "Registry status: draft"
    :requires-review "Registry status: requires review"
    :stale "Registry status: stale"
    (str "Registry status: " (name status))))

(def ^:private card-style
  {:background "#111c2e"
   :border "1px solid #263750"
   :borderRadius "12px"
   :padding "20px"
   :boxShadow "0 8px 24px rgba(2, 8, 23, 0.18)"})

(defn- entry-for [entries id]
  (get entries id))

(defn- notebook-card [{:keys [entry area question]}]
  [:article {:key (name (:id entry)) :style card-style}
   [:p {:style {:color "#66d9c5" :fontSize "0.72em" :fontWeight "700"
                :letterSpacing "0.08em" :margin "0 0 10px"}}
    area]
   [:h3 {:style {:fontSize "1.12em" :lineHeight "1.35" :margin "0 0 10px"
                 :color "#f8fafc"}}
    [:a {:href (notebook-href entry)
         :style {:color "#f5f8fc" :textDecoration "none"}}
     (:title entry)]]
   [:p {:style {:fontSize "0.95em" :lineHeight "1.5" :color "#d8e2ef"
                :margin "0 0 12px"}}
    question]
   [:p {:style {:fontSize "0.82em" :lineHeight "1.6" :color "#9fb0c4"
                :margin "0 0 18px"}}
    (:summary entry)]
   [:span {:style {:fontFamily "monospace" :fontSize "0.68em"
                   :color "#afbed0" :border "1px solid #40516a"
                   :borderRadius "999px" :padding "4px 8px"}}
    (registry-status-label (:status entry))]])

(defn- entry-link [entries id]
  (when-let [entry (entry-for entries id)]
    [:a {:key (name id) :href (notebook-href entry)
         :style {:display "inline-block" :color "#b6e5dd"
                 :border "1px solid #314761" :borderRadius "999px"
                 :padding "7px 11px" :fontSize "0.8em"
                 :textDecoration "none" :margin "0 7px 7px 0"}}
     (:title entry)]))

(def ^:private first-route-ids
  [:read-only-reachability
   :pro-rata-programme-progression
   :withdrawal-policy-comparison
   :independently-examine-allocation])

(defn- first-route-section [entries]
  [:section {:id "first-route" :style {:marginTop "42px"}}
   [:h2 {:style {:fontSize "1.45em" :margin "0 0 8px" :color "#f8fafc"}}
    "New to PRF? Read these four in order"]
   [:p {:style {:color "#9fb0c4" :lineHeight "1.6" :margin "0 0 18px"}}
    "Each notebook states what its evidence supports and what it does not show. Terms are defined in the glossary at docs/notebooks/GLOSSARY.md."]
   [:ol {:style {:color "#d8e2ef" :lineHeight "1.7" :paddingLeft "22px"}}
    (for [id first-route-ids
          :let [entry (entry-for entries id)]
          :when entry]
      [:li {:key (name id) :style {:marginBottom "10px"}}
       [:a {:href (notebook-href entry)
            :style {:color "#66d9c5" :fontWeight "650"}}
        (:title entry)]
       [:span {:style {:color "#9fb0c4" :fontSize "0.9em"}}
        (str " — " (:summary entry))]])]])

(defn- audience-section [entries]
  [:section {:style {:marginTop "42px"}}
   [:h2 {:style {:fontSize "1.45em" :margin "0 0 8px" :color "#f8fafc"}}
    "Choose a route through the research"]
   [:p {:style {:color "#9fb0c4" :lineHeight "1.6" :margin "0 0 18px"}}
    "Start from your role. Each path points to the same registry entries, with their current maturity labels."]
   [:div {:style {:display "grid" :gridTemplateColumns "repeat(auto-fit, minmax(250px, 1fr))"
                  :gap "12px"}}
    (for [{:keys [audience entry-ids]} audience-paths]
      [:article {:key audience :style (assoc card-style :padding "16px")}
       [:h3 {:style {:fontSize "0.96em" :margin "0 0 12px" :color "#f8fafc"}} audience]
       [:div (map #(entry-link entries %) entry-ids)]])]])

(defn- subject-section [entries]
  [:section {:style {:marginTop "42px"}}
   [:h2 {:style {:fontSize "1.45em" :margin "0 0 8px" :color "#f8fafc"}}
    "Explore by subject"]
   [:div {:style {:display "grid" :gridTemplateColumns "repeat(auto-fit, minmax(270px, 1fr))"
                  :gap "12px"}}
    (for [{:keys [title entry-ids]} subject-paths
          :let [links (keep #(entry-link entries %) entry-ids)]
          :when (seq links)]
      [:article {:key title :style (assoc card-style :padding "16px")}
       [:h3 {:style {:fontSize "0.96em" :margin "0 0 12px" :color "#f8fafc"}} title]
       [:div links]])]])

(defn- catalogue-section [registry]
  (let [entries (->> (notebook-navigation/visitor-notebooks registry)
                     (sort-by (comp str/lower-case :title)))]
    [:details {:id "catalogue"
               :style {:marginTop "42px" :borderTop "1px solid #263750"
                       :paddingTop "22px"}}
     [:summary {:style {:cursor "pointer" :fontSize "1.2em" :fontWeight "700"
                        :color "#f8fafc"}}
      (str "Browse the full notebook catalogue (" (count entries) ")")]
     [:p {:style {:color "#9fb0c4" :fontSize "0.82em" :lineHeight "1.6"}}
      "The featured paths above are the modernized starting points. The complete catalogue also includes drafts and exploratory work; registry labels describe notebook maturity, not protocol or deployment qualification."]
     [:div {:style {:display "grid" :gridTemplateColumns "repeat(auto-fit, minmax(250px, 1fr))"
                    :gap "8px"}}
      (for [entry entries]
        [:div {:key (name (:id entry))
               :style {:background "#0c1626" :border "1px solid #263750"
                       :borderRadius "8px" :padding "12px"}}
         [:a {:href (notebook-href entry)
              :style {:color "#e2edf8" :fontWeight "650"
                      :textDecoration "none"}}
          (:title entry)]
         [:p {:style {:color "#8fa2b8" :fontSize "0.74em" :lineHeight "1.5"
                      :margin "7px 0"}}
          (:summary entry)]
         [:span {:style {:color "#aebed0" :fontFamily "monospace"
                         :fontSize "0.64em"}}
          (registry-status-label (:status entry))]])]]))

(defn- research-lab-page []
  (let [registry (registry-data)
        entries (entry-index registry)
        primary (mapv (fn [{:keys [entry-id] :as path}]
                        (if-let [entry (entry-for entries entry-id)]
                          (assoc path :entry entry)
                          (throw (ex-info "Research Lab entry is missing from the notebook registry"
                                          {:entry-id entry-id}))))
                      primary-paths)
        modern-path-count (+ (count primary)
                             (count (filter #(entry-for entries %)
                                            [:pro-rata-multi-actor-rounding
                                             :portable-pro-rata-allocation
                                             :anatomy-of-a-transaction
                                             :cross-application-pro-rata-capability
                                             :portable-canonical-package])))]
    [:main {:style {:maxWidth "1120px" :margin "0 auto" :padding "24px 18px 64px"
                    :fontFamily "Inter, ui-sans-serif, system-ui, sans-serif"
                    :color "#f0f5fb" :background "#08111f"}}
     [:header {:style {:padding "42px 34px" :borderRadius "18px"
                       :background "linear-gradient(135deg, #10243a 0%, #0b192a 58%, #102a36 100%)"
                       :border "1px solid #29435b"}}
      [:p {:style {:fontFamily "monospace" :fontSize "0.76em" :fontWeight "700"
                   :letterSpacing "0.12em" :color "#66d9c5" :margin "0 0 16px"}}
       "PROTOCOL ROBUSTNESS FRAMEWORK · PUBLIC RESEARCH"]
      [:h1 {:style {:fontSize "clamp(2.2em, 6vw, 3.6em)" :lineHeight "1.05"
                    :letterSpacing "-0.04em" :margin "0 0 14px"
                    :color "#f8fafc"}}
       "PRF Research Lab"]
      [:p {:style {:fontSize "1.28em" :lineHeight "1.5" :color "#d5e3ee"
                   :maxWidth "780px" :margin "0 0 14px"}}
       "Explore how financial mechanisms can be defined, executed, challenged and independently verified."]
      [:p {:style {:fontSize "0.94em" :lineHeight "1.65" :color "#9fb0c4"
                   :maxWidth "790px" :margin "0"}}
       "Follow real definitions and reproducible examples. Each notebook states what its evidence supports, where the model stops, and which steps remain unqualified."]
      [:p {:style {:fontSize "0.94em" :lineHeight "1.65" :color "#d5e3ee"
                   :maxWidth "790px" :margin "14px 0 0"}}
       "New to PRF? Begin with the "
       [:a {:href "/notebooks/read_only_reachability.clj"
            :style {:color "#66d9c5" :fontWeight "650"}}
        "Read-only Reachability notebook"]
       ", which needs no prior knowledge. Terms such as pro-rata, manifest and ratification are defined in the repository glossary at docs/notebooks/GLOSSARY.md."]
      [:div {:style {:marginTop "24px" :display "flex" :gap "10px" :flexWrap "wrap"}}
       [:a {:href "#start-here" :style {:background "#66d9c5" :color "#08111f"
                                          :fontWeight "750" :padding "10px 15px"
                                          :borderRadius "8px" :textDecoration "none"}}
        "Choose a research path"]
       [:a {:href "#catalogue" :style {:border "1px solid #50657a" :color "#e2edf8"
                                         :padding "10px 15px" :borderRadius "8px"
                                         :textDecoration "none"}}
        "Browse all notebooks"]]
      [:p {:style {:fontSize "0.76em" :color "#aabbd0" :margin "18px 0 0"}}
       (str modern-path-count " selected modernized paths · public release qualification remains pending")]]

     [:section {:id "start-here" :style {:marginTop "38px"}}
      [:div {:style {:display "flex" :alignItems "end" :justifyContent "space-between"
                     :gap "16px" :flexWrap "wrap" :marginBottom "16px"}}
       [:div
        [:p {:style {:fontFamily "monospace" :fontSize "0.7em" :fontWeight "700"
                     :letterSpacing "0.1em" :color "#66d9c5" :margin "0 0 7px"}}
         "START WITH A QUESTION"]
        [:h2 {:style {:fontSize "1.6em" :margin "0" :color "#f8fafc"}}
         "Four paths into the research"]]
       [:p {:style {:color "#90a3b8" :fontSize "0.8em" :margin "0"}}
        "Notebook maturity is shown on every card."]]
      [:div {:style {:display "grid" :gridTemplateColumns "repeat(auto-fit, minmax(260px, 1fr))"
                     :gap "14px"}}
       (map notebook-card primary)]]

     [:section {:style {:marginTop "42px"}}
      [:h2 {:style {:fontSize "1.45em" :margin "0 0 8px" :color "#f8fafc"}}
       "More modernized notebooks"]
      [:p {:style {:color "#9fb0c4" :lineHeight "1.6" :margin "0 0 16px"}}
       "Portable packages, multi-actor allocation and transaction effects extend the main paths. The cross-application example keeps Sew's separate runtime boundary visible."]
      [:div {:style {:display "grid" :gridTemplateColumns "repeat(auto-fit, minmax(250px, 1fr))"
                     :gap "12px"}}
       (for [id [:pro-rata-multi-actor-rounding :portable-pro-rata-allocation
                 :anatomy-of-a-transaction :cross-application-pro-rata-capability
                 :portable-canonical-package]
             :let [entry (entry-for entries id)]
             :when entry]
         [:article {:key (name id) :style (assoc card-style :padding "16px")}
          [:h3 {:style {:fontSize "0.98em" :margin "0 0 8px" :color "#f8fafc"}}
           [:a {:href (notebook-href entry)
                :style {:color "#eaf3fc" :textDecoration "none"}}
            (:title entry)]]
          [:p {:style {:fontSize "0.78em" :lineHeight "1.55" :color "#9fb0c4"
                       :margin "0 0 12px"}}
           (:summary entry)]
          [:span {:style {:fontFamily "monospace" :fontSize "0.66em"
                          :color "#aebed0"}}
           (registry-status-label (:status entry))]])]]

     (first-route-section entries)
     (audience-section entries)
     (subject-section entries)
     (catalogue-section registry)

     [:footer {:style {:marginTop "42px" :padding "18px 20px"
                       :borderTop "1px solid #263750" :color "#8fa2b8"
                       :fontSize "0.78em" :lineHeight "1.65"}}
      "Local execution, source pinning and model evidence do not establish public-chain behavior, production readiness or public deployment. Read each notebook's evidence boundary before relying on its conclusions."]]))

^{:nextjournal.clerk/visibility {:code :hide :result :show}}
(clerk/html (research-lab-page))
