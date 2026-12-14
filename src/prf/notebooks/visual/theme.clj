(ns prf.notebooks.visual.theme
  "Scoped notebook theme based on daisyUI's pinned theme tokens."
  (:require [clojure.java.io :as io]))

(def daisyui-version "4.12.24")
(def echarts-version "5.5.1")
(def cytoscape-version "3.30.4")

(def ^:private theme-css
  (delay (slurp (io/resource "visual/notebook-theme.css"))))

(defn style-tag []
  "An inline, root-scoped stylesheet that leaves Clerk host styles untouched."
  [:style {:data-prf-visual-theme daisyui-version} @theme-css])

(defn frame
  "Wrap viewer content in the shared, scoped presentation theme."
  ([children] (frame :auto children))
  ([theme children]
   [:div.prf-visual {:data-theme (name theme)}
    (style-tag)
    children]))
