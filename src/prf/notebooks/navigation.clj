(ns prf.notebooks.navigation)

(def ^:private hidden-statuses #{:failed :requires-review :stale})

(defn visitor-notebooks
  "Return catalogue entries that should have visitor-facing notebook links."
  [registry]
  (filterv (fn [{:keys [status]}]
             (not (contains? hidden-statuses status)))
           (:notebooks registry)))
