^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full
  :nextjournal.clerk/dark-mode true}
(ns notebooks.forensic-reachability
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [resolver-sim.evidence.reachability :as reachability]))

;; # Following the Evidence: a Readable Reachability Investigation
;;
;; **In plain words:** An investigator has a map of records and asks two
;; questions. Which decision led to each payout? And is there any recorded
;; path from an authorisation to the payout that was challenged? This notebook
;; answers both with reachability over a small evidence map, and shows each
;; answer as a path of plain labels.
;;
;; **The case is constructed.** The records and links below are teaching data
;; for this notebook, not a real incident. The map is the only thing being
;; queried, so the answers hold only for the links it declares.

;; ## 1. How to read the map
;;
;; An arrow `A → B` means "A supports, authorises or leads to B". Reachability
;; asks whether a chain of arrows connects two records. It does not check
;; signatures, timestamps or who wrote each record.

(def records
  [{:node/id :alloc/entitlements :label "Pro-rata entitlements (package output)"}
   {:node/id :auth/decision :label "Operator authorisation decision"}
   {:node/id :review/certificate :label "Independent review certificate"}
   {:node/id :receipt/activation :label "Activation receipt"}
   {:node/id :pay/op-01 :label "Payout op-01 · Alice 31"}
   {:node/id :pay/op-02 :label "Payout op-02 · Bob 23"}
   {:node/id :pay/op-03 :label "Payout op-03 · Carol 16"}
   {:node/id :pay/op-04 :label "Payout op-04 · Carol 16 (second payout)"}
   {:node/id :ledger/operator-export :label "Operator ledger export"}
   {:node/id :allegation/carol :label "Allegation: Carol paid beyond entitlement"}
   {:node/id :note/meeting :label "Unrelated meeting note"}])

(def links
  [{:edge/from :auth/decision :edge/to :review/certificate}
   {:edge/from :review/certificate :edge/to :receipt/activation}
   {:edge/from :receipt/activation :edge/to :pay/op-01}
   {:edge/from :receipt/activation :edge/to :pay/op-02}
   {:edge/from :receipt/activation :edge/to :pay/op-03}
   {:edge/from :alloc/entitlements :edge/to :pay/op-01}
   {:edge/from :alloc/entitlements :edge/to :pay/op-02}
   {:edge/from :alloc/entitlements :edge/to :pay/op-03}
   {:edge/from :pay/op-01 :edge/to :ledger/operator-export}
   {:edge/from :pay/op-02 :edge/to :ledger/operator-export}
   {:edge/from :pay/op-03 :edge/to :ledger/operator-export}
   {:edge/from :pay/op-04 :edge/to :ledger/operator-export}
   {:edge/from :allegation/carol :edge/to :pay/op-04}])

(def evidence-map {:dag/nodes records :dag/edges links})

(def label-of
  (into {} (map (juxt :node/id :label)) records))

(defn- readable
  "Turn a list of record ids into a plain-language path."
  [ids]
  (str/join "  →  " (map label-of ids)))

(clerk/table
 {:head [:record :id]
  :rows (mapv (fn [{:keys [node/id label]}] [label (name id)]) records)
  :row-keys [:record :id]})

;; ## 2. Is the map well formed?
;;
;; Before asking questions, check that every link points at a declared record
;; and that the map contains no cycle. A cycle would make "led to" circular.

(def structural-errors (reachability/dag-structural-errors evidence-map))

;; ## 3. Which decision led to each payout?
;;
;; For each payout, ask whether the authorisation decision reaches it, and if
;; so show the shortest chain.

(def authorisation :auth/decision)

(def payout-trails
  (mapv (fn [payout]
          (let [path (reachability/dag-shortest-path evidence-map authorisation payout)]
            {:payout payout
             :reached? (reachability/dag-reachable? evidence-map authorisation payout)
             :trail (if path (readable path) "no recorded path")}))
        [:pay/op-01 :pay/op-02 :pay/op-03 :pay/op-04]))

(clerk/table
 {:head [:payout :reached-from-decision :trail]
  :rows (mapv (fn [{:keys [payout reached? trail]}]
                [(label-of payout) (if reached? "yes" "no") trail])
              payout-trails)
  :row-keys [:payout :reached-from-decision :trail]})

;; ## 4. What could have caused the challenged payout?
;;
;; `dag-ancestors` lists every record with a path into the challenged payout,
;; including the payout itself. Anything missing from this list has no declared
;; route to it.

(def challenged :pay/op-04)

(def ancestors-of-challenged
  (reachability/dag-ancestors evidence-map challenged))

(def descendants-of-allegation
  (reachability/dag-descendants evidence-map :allegation/carol))

(clerk/table
 {:head [:record :reaches-the-challenged-payout]
  :rows (mapv (fn [{:keys [node/id label]}]
                [label (if (contains? ancestors-of-challenged id) "yes" "no")])
              records)
  :row-keys [:record :reaches-the-challenged-payout]})

;; ## 5. What the allegation touches
;;
;; Following the allegation's arrows shows what it cites, directly or through
;; further records.

(clerk/table
 {:head [:record]
  :rows (mapv (fn [id] [(label-of id)]) (sort-by label-of descendants-of-allegation))
  :row-keys [:record]})

;; ## 6. What happens if the operator adds a missing link?
;;
;; Reachability only reflects the links that are declared. This experiment adds
;; one undeclared link, from the activation receipt to the challenged payout,
;; and asks whether the answer changes. The answer changes, which is the point:
;; a link is evidence only if someone can show it existed.

(def with-undeclared-link
  (update evidence-map :dag/edges conj {:edge/from :receipt/activation
                                        :edge/to challenged}))

(def authorised-after-link?
  (reachability/dag-reachable? with-undeclared-link authorisation challenged))

;; ## 7. Checks
;;
;; The notebook stops if any check fails, so the finding below rests on these.

(def checks
  {:map-is-well-formed (empty? structural-errors)
   :no-cycles-in-the-map (not (some #{:dag/cycle} structural-errors))
   :first-three-payouts-trace-to-the-decision
   (every? #(:reached? %) (take 3 payout-trails))
   :challenged-payout-has-no-decision-path
   (not (reachability/dag-reachable? evidence-map authorisation challenged))
   :unrelated-note-reaches-nothing
   (not (reachability/dag-reachable? evidence-map :note/meeting challenged))
   :undeclared-link-changes-the-answer
   (and (not (reachability/dag-reachable? evidence-map authorisation challenged))
        authorised-after-link?)})

(clerk/table
 {:head [:check :holds]
  :rows (map (fn [[check holds?]] [(name check) (if holds? "PASS" "FAIL")])
             checks)
  :row-keys [:check :holds]})

(when-not (every? true? (vals checks))
  (throw (ex-info "Forensic reachability examination failed"
                  {:checks checks :structural-errors structural-errors})))

;; ## 8. Finding

(clerk/html
 [:section
  [:h2 "Finding"]
  [:p (str "The challenged payout, " (label-of challenged) ", has no declared path "
           "from the operator's authorisation decision. Its only declared link is the "
           "allegation that cites it. The three earlier payouts each trace back to the "
           "decision through the review certificate and the activation receipt.")]
  [:h2 "What this does not establish"]
  [:ul
   [:li "Reachability uses only the links declared in this map. A missing link does not prove that no authorisation existed; it means none is recorded here."]
   [:li "The map is not authenticated: nothing here checks who wrote a record or when."]
   [:li "The undeclared-link experiment shows that the answer depends on the links, so each link needs its own evidence before it is relied on."]
   [:li "The records and labels are constructed teaching data, not a real incident."]]
  [:h2 "Questions for an investigation"]
  [:ul
   [:li "Is there a receipt or decision for op-04 that the map omits, and if so, where is it recorded?"]
   [:li "Who created the allegation's link to op-04, and does the ledger export show the same operation identifier?"]
   [:li "Would the operator's own system report op-04 as activated?"]]])
