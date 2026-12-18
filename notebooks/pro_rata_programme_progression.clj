^{:nextjournal.clerk/toc true
  :nextjournal.clerk/visibility {:code :fold :result :show}
  :nextjournal.clerk/width :full
  :nextjournal.clerk/dark-mode true}
(ns notebooks.pro-rata-programme-progression
  #:nextjournal.clerk{:visibility {:code :fold, :result :show}}
  (:require [clojure.data.json :as json]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [nextjournal.clerk :as clerk]
            [prf.notebooks.progression :as progression])
  (:import [java.security MessageDigest]))

;; # Pro-Rata Programme Progression
;;
;; **In plain words:** Starts from a constructed missing-payment allegation and
;; follows the retained shortfall case through funding, claims and accounting,
;; checking each step against the evidence. The allegation is illustrative, not
;; a historical incident.
;;
;;
;; Start with a constructed missing-payment allegation, then follow the retained
;; shortfall fixture from its committed source through reconstruction, proof
;; admission, local funding, claims and accounting. The allegation is not a
;; historical incident; this notebook projects existing evidence and does not
;; run a second lifecycle.

(def ^:private evidence-root "examples/partial-fill/evidence")

;; Find a pinned PRF host resource by path, or fail loudly if it is missing.
(defn- host-resource [path]
  (or (io/resource path)
      (let [file (io/file path)]
        (when (.isFile file) file))
      (throw (ex-info "Pinned PRF host resource is missing"
                      {:resource/path path}))))

;; Read one JSON file from the retained evidence folder.
(defn- read-json [relative-path]
  (with-open [reader (io/reader (host-resource (str evidence-root "/" relative-path)))]
    (json/read reader :key-fn keyword)))

;; Load the protected-capital withdrawal fixture: expected inputs and source artifacts.
(def protected-capital-fixture
  (-> "data/reference-fixtures/protected-capital-withdrawal-v1.edn"
      io/resource
      slurp
      edn/read-string))

;; Load the protected-capital reservation fixture.
(def protected-reservation-fixture
  (-> "data/reference-fixtures/protected-capital-reservation-v1.edn"
      io/resource
      slurp
      edn/read-string))

;; Load the local run report for the reservation demo.
(def protected-reservation-report
  (with-open [reader (io/reader (io/resource
                                "data/reference-fixtures/protected-capital-reservation-local-run-v1.json"))]
    (json/read reader :key-fn keyword)))

;; Load the constructed missing-payment case and its expected investigation results.
(def incident-forensic-fixture
  (-> "data/reference-fixtures/incident-forensic-v1.edn"
      io/resource
      slurp
      edn/read-string))

;; Load the independent-examination fixture.
(def independent-examination-fixture
  (-> "data/reference-fixtures/independent-examination-v1.edn"
      io/resource
      slurp
      edn/read-string))

;; Compute a file's SHA-256 digest from the host checkout.
(defn- sha256-file [path]
  (with-open [input (io/input-stream (host-resource path))]
    (let [digest (.digest (MessageDigest/getInstance "SHA-256")
                          (.readAllBytes input))]
      (apply str (map #(format "%02x" (bit-and 0xff %)) digest)))))

;; Compute a bundled resource's SHA-256 digest.
(defn- sha256-resource [path]
  (with-open [input (io/input-stream (io/resource path))]
    (let [digest (.digest (MessageDigest/getInstance "SHA-256")
                          (.readAllBytes input))]
      (apply str (map #(format "%02x" (bit-and 0xff %)) digest)))))

;; Check that the reservation run matches its pinned fixture: digests, the sequence of states, and the rejected and successful transactions.
(def protected-reservation-report-checks
  (let [expected (:observed-sequence protected-reservation-fixture)
        observed (:states protected-reservation-report)
        by-action (into {} (map (juxt :action identity)) observed)
        successful (filter #(= 1 (:status %))
                           (:transactions protected-reservation-report))
        rejected (filter #(= 0 (:status %))
                         (:transactions protected-reservation-report))]
    {:pinned-report-digest
     (= (get-in protected-reservation-fixture [:execution :report-sha256])
        (sha256-resource "data/reference-fixtures/protected-capital-reservation-local-run-v1.json"))
     :pinned-upstream-demo-source
     (= (get-in protected-reservation-fixture [:source :demo-sha256])
        (sha256-file "scripts/demos/protected_capital_reservation.py"))
     :pinned-evm-source-and-local-chain
     (and (= (get-in protected-reservation-fixture [:source :evm-revision])
             (:companion_head protected-reservation-report))
          (= (get-in protected-reservation-fixture [:execution :chain-id])
             (:chain_id protected-reservation-report))
          (empty? (:companion_worktree_status protected-reservation-report)))
     :capital-progression-matches-observed-report
     (every? (fn [{:keys [action result error gross protected reserved available revision]}]
               (if (= :rejected result)
                 (some #(and (= action (:action %))
                             (= error (:expected_error %))) rejected)
                 (let [state (get by-action action)]
                   (and state
                        (= gross (:gross state))
                        (= protected (:protected state))
                        (= reserved (:reserved state))
                        (= available (:available state))
                        (= revision (:revision state))))))
             expected)
     :all-rejected-transactions-mined-and-rolled-back
     (and (= 5 (count rejected))
          (= 11 (count successful))
          (= :candidate-adaptation-passed
             (get-in protected-reservation-fixture [:execution :runner-status])))}))

;; Check each pinned protected-capital artifact against its recorded SHA-256.
(def protected-capital-artifact-checks
  (mapv (fn [{:keys [artifact/id path sha256]}]
          (let [observed (sha256-file path)]
            {:artifact/id id :path path :expected sha256
             :observed observed :matches? (= sha256 observed)}))
        (get-in protected-capital-fixture [:source :artifacts])))

;; Check each pinned independent-examination artifact against its recorded SHA-256.
(def independent-examination-artifact-checks
  (mapv (fn [{:keys [artifact/id path sha256]}]
          (let [observed (sha256-file path)]
            {:artifact/id id :path path :expected sha256
             :observed observed :matches? (= sha256 observed)}))
        (get-in independent-examination-fixture [:source :artifacts])))

;; Load the qualification record and the v3 live-context evidence files.
(def qualification (read-json "qualification.json"))
(def v3-manifest (read-json "v3-live-context/manifest.json"))
(def clojure-replay (read-json "v3-live-context/clojure-replay.json"))
(def rust-replay (read-json "v3-live-context/rust-replay.json"))
(def reconciliation (read-json "v3-live-context/reconciliation.json"))
(def accounting-journal (read-json "v3-live-context/accounting-journal.json"))
(def accounting-states (read-json "v3-live-context/accounting-states.json"))
(def terminal-observation (read-json "v3-live-context/terminal-observation.json"))
(def observed-transfers (read-json "v3-live-context/transfers.json"))
(def negative-source-results (read-json "negative-source/results.json"))
(def reserve-identity (read-json "v3-live-context/identity.json"))

;; The fields compared between the Clojure and Rust replays.
(def replay-fields
  [:prepared-operation-root
   :realized-statement-root
   :allocation-claim-leaves
   :allocation-claim-root
   :allocation-binding-root
   :operation-id
   :canonical-entitlement-set-root
   :evm-entitlement-table-root
   :reserve-state-commitment
   :entitlement-representation-descriptor-root])

;; True when the Clojure and Rust replays agree on those fields.
(def replay-matches?
  (and (:independentReplayEqual v3-manifest)
       (= (select-keys clojure-replay replay-fields)
          (select-keys rust-replay replay-fields))))

;; Expected payment to each participant, from the qualification record.
(def claim-payments
  (into {}
        (map (juxt :beneficiary :allocated))
        (:participants qualification)))

;; Payments observed on-chain from the settlement address to each participant.
(def observed-claim-payments
  (into {}
        (map (fn [{:keys [to amount]}] [to amount]))
        (filter #(and (= (:to (first observed-transfers)) (:from %))
                      (some #{(:to %)} (keys claim-payments)))
                observed-transfers)))

;; Reconciliation checks: capital, requests, claim settlement, restricted capital, terminal custody and journal balances.
(def accounting-checks
  {:source-capital (get-in reconciliation [:sourceCapital :holds])
   :requests (get-in reconciliation [:requests :holds])
   :claim-settlement (get-in reconciliation [:claimSettlement :holds])
   :restricted-capital (get-in reconciliation [:restrictedCapitalSettlement :holds])
   :terminal-custody (get-in reconciliation [:terminalCustody :holds])
   :journal-custody (get-in accounting-journal [:reconciliation :custody_at_every_observation])
   :claim-liabilities (get-in accounting-journal [:reconciliation :claim_liability_at_each_activated_state])})

;; The state in which the operation was activated (funded).
(def activated-state
  (some #(when (= "activated" (get-in % [:observation :stage])) %)
        (:states accounting-states)))

;; True when the requested, available, unmet and allocated totals are consistent.
(def inputs-and-allocation-match?
  (and (= 100 (:requested qualification))
       (= 70 (:available qualification))
       (= 30 (:unmet qualification))
       (= 70 (reduce + 0 (map :allocated (:participants qualification))))
       (= 70 (:entitlementTotal v3-manifest))))

;; True when the activated liability and the observed claim payments match the allocation.
(def activation-match?
  (and (= 70 (get-in activated-state [:observation :outstandingLiability]))
       (= 70 (get-in reconciliation [:claimSettlement :fundedToAllocator]))
       (= claim-payments observed-claim-payments)
       (= 70 (reduce + 0 (vals observed-claim-payments)))))

;; True when the operation closed with no outstanding liability, the reserve was finalised, and all accounting checks held.
(def terminal-match?
  (and (= "Closed" (:operationState terminal-observation))
       (zero? (:outstandingLiability terminal-observation))
       (true? (:reserveFinalized terminal-observation))
       (= 8 (count (:states accounting-states)))
       (every? true? (vals accounting-checks))))

;; The participant record for the Carol example used in the forensic case.
(def carol-participant
  (some #(when (= "Carol" (:name %)) %) (:participants qualification)))
;; The address the settlement transfers were sent from.
(def settlement-address (:to (first observed-transfers)))
;; The observed claim transfer to Carol's beneficiary address.
(def carol-claim-transfer
  (some #(when (and (= settlement-address (:from %))
                    (= (:beneficiary carol-participant) (:to %))
                    (= (:allocated carol-participant) (:amount %))) %)
        observed-transfers))
;; The observed refund of restricted capital, sent to the same address after closure.
(def carol-restricted-refund
  (some #(when (and (= (:reserve terminal-observation) (:from %))
                    (= (:refundBeneficiary terminal-observation) (:to %))
                    (= (:protectedCapitalRefunded terminal-observation) (:amount %))) %)
        observed-transfers))
;; Checks that the forensic case's expected amounts and states match the evidence.
(def forensic-checks
  {:carol-allocation-matches-fixture
   (= (get-in incident-forensic-fixture [:case :allegation :amount])
      (:allocated carol-participant))
   :claim-transfer-matches-beneficiary
   (and carol-claim-transfer
        (= (get-in incident-forensic-fixture
                   [:expected-investigation :claim-transfer-amount])
           (:amount carol-claim-transfer))
        (= (:beneficiary carol-participant) (:to carol-claim-transfer)))
   :claim-and-refund-are-distinct
   (and carol-claim-transfer carol-restricted-refund
        (= (get-in incident-forensic-fixture
                   [:expected-investigation :restricted-capital-refund])
           (:amount carol-restricted-refund))
        (not= carol-claim-transfer carol-restricted-refund))
   :claim-liability-is-zero
   (= (get-in incident-forensic-fixture
              [:expected-investigation :outstanding-liability])
      (:outstandingLiability terminal-observation))
   :operation-is-closed
   (= (get-in incident-forensic-fixture
              [:expected-investigation :terminal-operation-state])
      (:operationState terminal-observation))
   :aggregate-unmet-request-matches
   (= (get-in incident-forensic-fixture
              [:expected-investigation :unmet-request])
      (:unmet qualification))})
;; The finding text: what was paid, and what was refunded separately.
(def forensic-finding
  {:scenario (get-in incident-forensic-fixture [:case :classification])
   :subject (str (get-in incident-forensic-fixture [:case :allegation :subject])
                 "'s fixture-bound beneficiary address")
   :expected-claim (:allocated carol-participant)
   :observed-claim-transfer (:amount carol-claim-transfer)
   :separate-restricted-refund (:amount carol-restricted-refund)
   :conclusion (if (every? true? (vals forensic-checks))
                 (str "The retained local fixture records the exact "
                      (:amount carol-claim-transfer)
                      "-unit claim transfer to Carol's committed beneficiary address. A separate "
                      (:amount carol-restricted-refund)
                      "-unit restricted-capital refund went to the same address after terminal closure. Carol's remaining 6 units of requested amount are unmet demand, not an outstanding claim.")
                 "The retained evidence does not support a complete finding; inspect failed checks.")
   :limits (:limitations incident-forensic-fixture)})

;; Every check the progression must pass. The notebook stops if any fails.
(def required-checks
  {:independent-replay replay-matches?
   :protected-reservation-local-observation
   (and (every? true? (vals protected-reservation-report-checks))
        (= :fx-04-protected-capital-and-withdrawal
           (:family/id protected-reservation-fixture)))
   :reference-allocation inputs-and-allocation-match?
   :funded-activation-and-withdrawals activation-match?
   :proof-and-admission-evidence-present
   (and (str/includes? (:sp1SdkProofVerification v3-manifest) "passed")
        (str/includes? (:registryAdmission v3-manifest) "passed")
        (str/includes? (:evmGroth16VerifierTest v3-manifest) "passed"))
   :forensic-claim-and-refund-distinction (every? true? (vals forensic-checks))
   :terminal-accounting terminal-match?
   :pinned-protected-capital-artifacts
   (and (= :fx-04-protected-capital-and-withdrawal
           (:fixture/id protected-capital-fixture))
        (seq protected-capital-artifact-checks)
        (every? :matches? protected-capital-artifact-checks))
   :independent-examination-record
   (and (= :fx-05-independent-examination
           (:fixture/id independent-examination-fixture))
        (= 4 (count negative-source-results))
        (every? #(= "rejected" (:result %)) negative-source-results)
        (every? #(str/includes? (:boundary %) "no EVM transaction attempted")
                negative-source-results)
        (every? :matches? independent-examination-artifact-checks))})

(when-not (every? true? (vals required-checks))
  (throw (ex-info "Retained pro-rata progression evidence is inconsistent"
                  {:checks required-checks
                   :clojure-replay (select-keys clojure-replay replay-fields)
                   :rust-replay (select-keys rust-replay replay-fields)
                   :observed-claim-payments observed-claim-payments
                   :expected-claim-payments claim-payments})))

(def stages
  [{:id :application-manifest-binding
    :title "Application definition → this operation"
    :purpose "PRF has a real concept-catalogue manifest and a separate pro-rata use-case, but no application manifest currently binds them to this partial-fill operation."
    :depends-on "A supported application-level manifest binding."
    :inputs "The specific shortfall request and reserve policy shown in the next stage."
    :source "The separate manifest and use-case shown in From Manifest to Outcome."
    :outcome "The operation is not represented as manifest-authorized."
    :checks "The missing binding is visible and not inferred from matching examples."
    :evidence "notebooks/manifest_to_outcome.clj"
    :status :not-established
    :status-reason "Current artifacts do not connect the concept manifest to this operation."
    :runtime "Notebook presentation; no execution claim at this stage."
    :authority "No application authority is inferred from the manifest or fixture."}
   {:id :protected-capital-reservation
    :title "Protected capital, reservation and stale-state rejection"
    :purpose "A separate local EVM trace shows how a bounded reservation reduces available capital without moving custody, and why a released balance does not revive a stale operation commitment."
    :depends-on "Pinned OnchainShortfallReserveV2 and ProductionProRataAllocatorV2 source, plus a local test token."
    :inputs "100 units deposited; 10 protected; reservation attempt for 91; valid reservation for 20; stale operation commitment captured at revision 0."
    :source "data/reference-fixtures/protected-capital-reservation-local-run-v1.json; pinned PRF and prf-evm source revisions."
    :outcome "90 available → 70 while 20 is reserved → 90 after release; revision advances from 0 to 2 and the old commitment remains rejected."
    :checks (str "Locally adapted trace verified: "
                 (every? true? (vals protected-reservation-report-checks))
                 ". The pinned upstream runner still omits the required one-time ratification-authority binding.")
    :evidence "Local Anvil transactions and state observations, bound to source and report digests; execution report is retained in the fixture family."
    :status :blocked
    :status-reason "The trace passes with a one-line local runner adaptation; the pinned upstream demo itself fails before the stale-commitment check because it does not bind ratification authority. The adaptation is not represented as an upstream fix."
    :runtime "Local Anvil, pinned Solidity source, temporary Foundry build with dependency shims."
    :authority "Synthetic IDs and test ERC-20 only; no proof admission, successful funding, entitlement activation, depositor credit semantics or public-chain qualification."}
   {:id :source-bound-input
    :title "Source-bound request and reserve policy"
    :purpose "The retained local fixture fixes the request, available capital, reserve snapshot and operation identity."
    :depends-on "Fixture source, reserve policy and deployment context."
    :inputs (str (:requested qualification) " requested; " (:available qualification)
                 " available; " (:unmet qualification) " unmet; 10 restricted units."
                 " Requests: "
                 (str/join ", "
                  (map (fn [{:keys [name requested]}]
                         (str name " " requested))
                       (:participants qualification))))
    :source "examples/partial-fill/evidence/v3-live-context/manifest.json and qualification.json"
    :outcome (str "Prepared operation " (:preparedOperationRoot v3-manifest)
                  "; reserve snapshot " (:reserveStateCommitment v3-manifest) ".")
    :checks "The available amount is distinct from restricted capital; unmet requests are not liabilities."
    :evidence "v3-live-context/manifest.json; v3-live-context/identity.json"
    :status :completed
    :status-reason "Recorded in the source-bound local fixture."
    :runtime "Fixture generation and PRF source-bound preparation."
    :authority "Controlled test fixture; does not authenticate real-world requests or ownership."}
   {:id :allocation-and-reconstruction
    :title "Allocation and independent reconstruction"
    :purpose "Clojure and Rust replay the same source-bound operation and produce equal committed projections."
    :depends-on "The source-bound request and operation identity."
    :inputs "Three requests: 50, 30 and 20 units; 70 units available."
    :source "v3-live-context/clojure-replay.json; v3-live-context/rust-replay.json"
    :outcome "Alice 35, Bob 21, Carol 14; 30 remains unmet."
    :checks (str "Replay projections equal: " replay-matches?
                 "; allocated amount equals activated entitlement: " (:entitlementTotal v3-manifest) ".")
    :evidence "Matching operation, allocation, entitlement and reserve roots in both replay records."
    :status :completed
    :status-reason "Independent Clojure/Rust replay equality is recorded and checked here."
    :runtime "Clojure and Rust source-bound replay."
    :authority "Deterministic reproduction does not prove source truth or authorize custody movement."}
   {:id :proof-and-admission
    :title "Proof verification and statement admission"
    :purpose "A retained SP1 proof is checked against the source-bound statement and admitted under the configured verifier, registry, configuration and genesis roots."
    :depends-on "The exact source-bound statement and entitlement commitments."
    :inputs (str (:proofSystem v3-manifest) "; program " (:program v3-manifest)
                 "; vkey " (:vkey v3-manifest) ".")
    :source "v3-live-context/manifest.json; proof.json; registry-admission-test.log"
    :outcome (str (:sp1SdkProofVerification v3-manifest) "; " (:registryAdmission v3-manifest) ".")
    :checks (str (:evmGroth16VerifierTest v3-manifest) "; " (:stage2Qualification v3-manifest) ".")
    :evidence "Retained local SP1 verification, EVM verifier test and registry-admission evidence."
    :status :completed
    :status-reason "Passed in local qualification evidence only."
    :runtime "SP1 tooling and local EVM verifier/admission contracts."
    :authority "Fixture roots and test authority; no public deployment or external authority qualification."}
   {:id :funding-and-activation
    :title "Funding and activation"
    :purpose "The qualified local route transfers exactly the available amount and records the matching claimant liability."
    :depends-on "Source-bound proof, admission and the controlled reserve/controller fixture."
    :inputs "80 units deposited; 10 restricted; 70 available for allocation."
    :source "v3-live-context/accounting-states.json; stage-2 Foundry qualification."
    :outcome "70 funded to the allocator and 70 recorded as activated liability."
    :checks (str "Funding and activation match: " activation-match? ".")
    :evidence (str (:ratificationFundingWithdrawals v3-manifest) "; "
                   (:stage2QualificationTests v3-manifest) ".")
    :status :completed
    :status-reason "Local Foundry chain ID 31337 evidence; not a mined-chain receipt."
    :runtime "Solidity/EVM reserve and ratification controller."
    :authority "Local fixture-appointed authority; not production-qualified."}
   {:id :beneficiary-claims
    :title "Independent beneficiary claims"
    :purpose "The three committed beneficiary claims pay their exact amounts and consume the corresponding liability."
    :depends-on "Activated entitlement table and funded settlement."
    :inputs "Single-use fixed claims of 35, 21 and 14 units."
    :source "v3-live-context/transfers.json; v3-live-context/accounting-states.json"
    :outcome "35 + 21 + 14 paid; claimant liability reaches zero."
    :checks (str "Observed payout map matches fixture beneficiaries and allocations: "
                 (= claim-payments observed-claim-payments) ".")
    :evidence "Local ERC-20 transfer log and getter observations in the retained evidence set."
    :status :completed
    :status-reason "Local EVM observation only; no public chain receipt."
    :runtime "Existing settlement withdrawal path in the local Foundry fixture."
    :authority "Claims are fixture-bound and independent of the activation signer after activation."}
   {:id :accounting-and-examination
    :title "Accounting and terminal examination"
    :purpose "The retained journal reconciles source capital, unmet requests, claimant payments, restricted refund and terminal custody."
    :depends-on "Funding, activation, all three claims and terminal reserve finalization."
    :inputs "Eight local state observations and five token transfers."
    :source "v3-live-context/accounting-journal.json; reconciliation.json; terminal-observation.json"
    :outcome (str "Operation " (:operationState terminal-observation)
                  "; outstanding liability " (:outstandingLiability terminal-observation)
                  "; reserve finalized " (:reserveFinalized terminal-observation) ".")
    :checks "80 = 35 + 21 + 24 ending balances; 70 = 35 + 21 + 14 claimed; separate restricted refund = 10."
    :evidence (str "Derived accounting projection digest "
                   (get-in v3-manifest [:accountingJournal :projectionDigest]) ".")
    :status :completed
    :status-reason "Local reconciliation passes; V2 and V3 evidence remain separate runs."
    :runtime "Independent replay plus derived local accounting journal."
    :authority "This is not a complete census of external obligations or a universal ledger."}
   {:id :depositor-credit-and-public-chain-qualification
    :title "Depositor refunds and public-chain qualification"
    :purpose "The evidence does not qualify depositor-owned refundable credits or public-chain execution."
    :depends-on "A qualified depositor-credit controller and separate network qualification."
    :inputs "This fixture uses a sponsor deposit and restricted-capital policy, not individually owned refundable contribution credits."
    :source "V3 fixture README and qualification manifest."
    :outcome "The broader P1 depositor withdrawal design and public-chain execution remain outside this completed local fixture."
    :checks "No deployment, public transaction, migration or P1 depositor-credit semantics are inferred."
    :evidence (:network v3-manifest)
    :status :not-established
    :status-reason "The retained evidence explicitly says public-chain qualification is absent; depositor credits are not modeled."
    :runtime "Not implemented in this fixture."
    :authority "No production authority, deployment, or public-chain claim."}])

(clerk/html
 [:section
  [:h2 "Incident question: Carol says she was not paid"]
  [:p (str "This is a " (name (get-in incident-forensic-fixture [:case :classification]))
           " investigation question applied to a retained local Foundry fixture, not a historical incident or an actual claimant report. The operator-side record says settlement completed. Can the retained evidence show whether the fixture recorded Carol's claim payment?")]
  (clerk/table
   {:head [:identity :recorded-value]
    :rows [["Chain" (:chainId terminal-observation)]
           ["Operation" (:operationId terminal-observation)]
           ["Reserve policy root" (:policyRoot terminal-observation)]
           ["Entitlement root" (:evm-entitlement-table-root clojure-replay)]
           ["Carol's committed beneficiary" (:beneficiary carol-participant)]]
    :row-keys [:identity :recorded-value]})
  (clerk/table
   {:head [:investigation-step :evidence :result]
    :rows [["Find the obligation" "Source-bound request and entitlement table" (str (:requested carol-participant) " requested; " (:allocated carol-participant) " allocated to " (:beneficiary carol-participant) "; " (:unfilled carol-participant) " unmet request.")]
           ["Inspect admission" "Pinned V3 manifest and local admission tests" (str (:proofSystem v3-manifest) "; " (:registryAdmission v3-manifest) ".")]
           ["Inspect transactions and receipts" "v3-live-context/transfers.json; retained local ERC-20 Transfer observations" (if carol-claim-transfer (str (:amount carol-claim-transfer) " units transferred from " (:from carol-claim-transfer) " to " (:to carol-claim-transfer) ".") "No matching 14-unit settlement transfer was found.")]
           ["Separate other payments" "Reserve transfer and terminal observation" (str (:amount carol-restricted-refund) " units were a separate restricted-capital refund, not part of the claimant entitlement.")]
           ["Reconcile accounting" "Derived journal and terminal observation" (str (:operationState terminal-observation) "; outstanding claim liability " (:outstandingLiability terminal-observation) ".")]]
    :row-keys [:investigation-step :evidence :result]})
  [:h3 "Bounded finding"]
  [:p (:conclusion forensic-finding)]
  (clerk/table
   {:head [:limitation]
    :rows (mapv vector (:limits forensic-finding))
    :row-keys [:limitation]})
  [:h2 "The reference case"]
  [:h3 "A separate reserve-control trace"]
  [:p "This local EVM sequence is related to the accounting path but is a separate synthetic operation. It demonstrates reservation and stale-state protection; it does not supply the funding or claims for the 70-unit settlement fixture below."]
  (clerk/table
   {:head [:action :gross :protected :reserved :available :revision :result]
    :rows (mapv (fn [{:keys [action gross protected reserved available revision result error]}]
                  [action gross protected reserved available revision
                   (if (= :rejected result) (str "rejected: " error) "observed")])
                (:observed-sequence protected-reservation-fixture))
    :row-keys [:action :gross :protected :reserved :available :revision :result]})
  (clerk/table
   {:head [:report-check :passed]
    :rows (mapv (fn [[check passed?]] [(name check) passed?])
                protected-reservation-report-checks)
    :row-keys [:report-check :passed]})
  [:p {:style {:color "#fbbf24"}}
   "The pinned framework demo currently omits the reserve's one-time ratification-authority binding. This retained candidate run used a local runner adaptation to reach the intended stale-state checks; the owner should fix and requalify the upstream demo before this path is marked complete."]
  [:p "Three participants request 100 units. The fixture has 80 deposited: 10 restricted and 70 available. Pro-rata allocation pays 35, 21 and 14; the remaining 30 is unmet demand, not a deferred entitlement or recognized loss."]
  (clerk/table
   {:head [:participant :requested :allocated :unmet]
    :rows (mapv (fn [{:keys [name requested allocated unfilled]}]
                  [name requested allocated unfilled])
                (:participants qualification))})
  (clerk/table
   {:head [:pinned-protected-capital-artifact :path :sha256 :verified]
    :rows (mapv (fn [{:keys [artifact/id path expected matches?]}]
                  [id path expected matches?])
                protected-capital-artifact-checks)
    :row-keys [:pinned-protected-capital-artifact :path :sha256 :verified]})
  (clerk/table
   {:head [:independent-examination-artifact :path :sha256 :verified]
    :rows (mapv (fn [{:keys [artifact/id path expected matches?]}]
                  [id path expected matches?])
                independent-examination-artifact-checks)
    :row-keys [:independent-examination-artifact :path :sha256 :verified]})
  (clerk/table
   {:head [:rejected-source-mutation :result :diagnostic :execution-boundary]
    :rows (mapv (fn [{:keys [case result diagnostic boundary]}]
                  [case result diagnostic boundary])
                negative-source-results)
    :row-keys [:rejected-source-mutation :result :diagnostic :execution-boundary]})
  [:p {:style {:color "#fbbf24"}}
   "The first stage is not complete: the current concept manifest does not bind to this operation. The local execution fixture is shown directly with its source and authority limits."]])

(clerk/html (progression/render stages))

(clerk/html
 [:section
  [:h2 "Follow the related demonstrations"]
  [:ul
   [:li [:a {:href "/notebooks/manifest_to_outcome.clj"} "From Manifest to Outcome"]
    " — real catalogue manifest and pro-rata use-case, with the missing application-manifest link shown explicitly."]
   [:li [:a {:href "/notebooks/evaluate_pro_rata_allocation.clj"} "Pro-Rata Evaluation API"]
    " — standalone content-addressed evaluation and tamper check."]
   [:li [:a {:href "/notebooks/withdrawal_policy_comparison.clj"} "Withdrawal Order Under Shortfall"]
    " — a separate synthetic policy comparison; not the source-bound EVM case above."]
   [:li [:a {:href "/notebooks/composed_pro_rata_v2_settlement.clj"} "From Shortfall to Settlement"]
    " — a distinct retained prf-evm fixture; its version and qualification boundary are described in that notebook."]
   [:li [:a {:href "/notebooks/protocol_provenance.clj"} "Protocol Provenance"]
    " — inspect the pinned implementation sources and dependency boundaries."]]])
