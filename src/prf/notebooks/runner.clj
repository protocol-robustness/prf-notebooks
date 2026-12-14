(ns prf.notebooks.runner
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.java.shell :as shell]
            [clojure.set :as set]
            [clojure.pprint :as pprint]
            [clojure.string :as str])
  (:import [java.nio.file Files Path Paths LinkOption CopyOption StandardCopyOption]
           [java.util.jar JarFile]
           [java.security MessageDigest]))

(defn fail! [message]
  (binding [*out* *err*] (println message))
  (System/exit 2))

(defn- discover-repo-root []
  (if-let [configured (System/getenv "PRF_NOTEBOOKS_REPO")]
    (-> (Paths/get configured (make-array String 0)) .toAbsolutePath .normalize)
    (if-let [source (io/resource "notebooks/index.clj")]
      (-> (Paths/get (.toURI source)) .getParent .getParent .toAbsolutePath .normalize)
      (fail! "Cannot locate prf-notebooks source; set PRF_NOTEBOOKS_REPO."))))
(def repo-root (discover-repo-root))
(def cache-root
  (-> (Paths/get (or (System/getenv "PRF_NOTEBOOKS_CACHE")
                     (str (System/getProperty "user.home") "/.cache/prf-notebooks"))
                 (make-array String 0))
      .toAbsolutePath .normalize))
(def config
  (edn/read-string (slurp (.toFile (.resolve repo-root "data/notebook-runtime.edn")))))
(def registry
  (edn/read-string (slurp (.toFile (.resolve repo-root "data/notebooks.edn")))))
(def deps-config
  (edn/read-string (slurp (.toFile (.resolve repo-root "deps.edn")))))
(def by-id (into {} (map (juxt :id identity) (:notebooks registry))))

(defn registry-source-errors [root notebook-registry]
  (->> (:notebooks notebook-registry)
       (keep (fn [{:keys [id path]}]
               (when-not (and (string? path)
                              (Files/isRegularFile (.resolve ^Path root path)
                                                   (make-array LinkOption 0)))
                 {:notebook/id id :notebook/path path})))
       vec))

(defn setup-options [args]
  (let [valid #{"--standalone" "--prf-host" "--packages"
                "--external-application" "--all"}
        supplied (set args)
        unknown (set/difference supplied valid)]
    (cond
      (seq unknown) {:error :unknown-options :options unknown}
      (empty? supplied) {:error :missing-options}
      :else {:standalone (contains? supplied "--standalone")
             :prf-host (contains? supplied "--prf-host")
             :packages (contains? supplied "--packages")
             :external-application (contains? supplied "--external-application")
             :all (contains? supplied "--all")})))

(defn namespace-inventory [classpath-paths]
  (let [namespace-path? #(or (re-matches #"prf/canonical/[^/]+\.clj" %)
                             (re-matches #"resolver_sim/notebook_support/.+\.clj" %)
                             (re-matches #"notebooks/.+\.clj" %))
        directory-entries
        (mapcat (fn [entry]
                  (let [root (Paths/get (str entry) (make-array String 0))]
                    (if (Files/isDirectory root (make-array LinkOption 0))
                      (for [file (file-seq (.toFile root))
                            :when (and (.isFile file)
                                       (namespace-path?
                                        (str/replace
                                         (str (.relativize root (.toPath file)))
                                         "\\" "/")))]
                        [(str/replace (str (.relativize root (.toPath file))) "\\" "/")
                         (str (.toAbsolutePath (.toPath file)))])
                      [])))
                classpath-paths)
        jar-entries
        (mapcat (fn [entry]
                  (let [root (Paths/get (str entry) (make-array String 0))]
                    (if (and (Files/isRegularFile root (make-array LinkOption 0))
                             (str/ends-with? (str root) ".jar"))
                      (with-open [jar (JarFile. (.toFile root))]
                        (vec (for [item (enumeration-seq (.entries jar))
                                   :let [name (.getName item)]
                                   :when (and (not (.isDirectory item)) (namespace-path? name))]
                               [name (str (.toAbsolutePath root) "!/" name)])))
                      [])))
                classpath-paths)]
    (->> (concat directory-entries jar-entries)
         (group-by first)
         (into {} (map (fn [[namespace sources]]
                         [namespace (mapv second sources)]))))))

(defn duplicate-canonical-namespaces [classpath-paths]
  (into {} (filter (fn [[namespace sources]]
                     (and (str/starts-with? namespace "prf/canonical/")
                          (> (count sources) 1)))
                   (namespace-inventory classpath-paths))))

(defn source-fingerprint [source]
  (let [separator (.lastIndexOf ^String source "!/")
        bytes (if (neg? separator)
                (Files/readAllBytes (Paths/get source (make-array String 0)))
                (let [jar-path (subs source 0 separator)
                      entry-name (subs source (+ separator 2))]
                  (with-open [jar (JarFile. jar-path)]
                    (if-let [entry (.getEntry jar entry-name)]
                      (with-open [stream (.getInputStream jar entry)]
                        (.readAllBytes stream))
                      (throw (ex-info "Classpath JAR entry disappeared"
                                      {:source source}))))))
        digest (MessageDigest/getInstance "SHA-256")]
    (apply str (map #(format "%02x" (bit-and 0xff %)) (.digest digest bytes)))))

(defn conflicting-notebook-source-copies [namespace-sources]
  (into {}
        (filter (fn [[_ sources]]
                  (> (count (set (map source-fingerprint sources))) 1)))
        (filter (fn [[namespace sources]]
                  (and (or (str/starts-with? namespace "resolver_sim/notebook_support/")
                           (str/starts-with? namespace "notebooks/"))
                       (> (count sources) 1)))
                namespace-sources)))

(defn git-sha [alias coordinate]
  (get-in deps-config [:aliases alias :extra-deps coordinate :git/sha]))

(defn validate-config! []
  (let [registered (set (keys by-id))
        classified (set (keys (:notebooks config)))
        expected {:prf-host (select-keys (:prf-host config) [:git/url :git/sha])
                  :canonical (select-keys (get-in config [:packages :canonical]) [:git/url :git/sha])
                  :allocation (select-keys (get-in config [:packages :allocation]) [:git/url :git/sha])}
        actual {:prf-host {:git/url (get-in deps-config [:aliases :prf-host :extra-deps
                                                          'protocol-robustness/framework :git/url])
                           :git/sha (git-sha :prf-host 'protocol-robustness/framework)}
                :canonical {:git/url (get-in deps-config [:aliases :portable-packages :extra-deps
                                                           'prf/canonical :git/url])
                            :git/sha (git-sha :portable-packages 'prf/canonical)}
                :allocation {:git/url (get-in deps-config [:aliases :portable-packages :extra-deps
                                                            'prf/pro-rata-allocation :git/url])
                             :git/sha (git-sha :portable-packages 'prf/pro-rata-allocation)}}
        actual (into {} (map (fn [[k v]] [k (into {} (remove (comp nil? val)) v)]) actual))]
    (when-not (= registered classified)
      (fail! (str "Notebook classifications do not match registry. Unclassified: "
                  (pr-str (set/difference registered classified))
                  "; unknown: " (pr-str (set/difference classified registered)))))
    (when-not (every? #{:standalone :package-dependent :prf-hosted
                        :external-application}
                      (vals (:notebooks config)))
      (fail! "Every runnable notebook must have a supported dependency classification."))
    (when (some #(= :external-application %) (vals (:notebooks config)))
      (when-not (and (get-in config [:external-applications :sew :git/url])
                     (get-in config [:external-applications :sew :git/sha])
                     (= (get-in config [:external-applications :sew :declared-prf-core-revision])
                        (get-in config [:external-applications :sew :prf-core :git/sha]))
                     (get-in config [:external-applications :sew :prf-core :git/url])
                     (get-in config [:external-applications :sew :prf-core :classpath-alias])
                     (get-in config [:external-applications :sew :prf-core :fixture-blobs])
                     (get-in config [:external-applications :sew :packages :protocol-model])
                     (get-in config [:external-applications :sew :packages :reference-validation])
                     (get-in config [:external-applications :sew :packages :pro-rata-economics])
                     (get-in config [:external-applications :sew :packages :research-models])
                     (true? (get-in config [:external-applications :sew
                                            :override-prf-core-with-qualified-compatible-core?])))
        (fail! "External-application notebooks need pinned source and compatible-core profiles.")))
    (doseq [classpath-aliases [(get-in config [:prf-host :classpath-alias])
                               (get-in config [:external-applications :sew
                                               :prf-core :classpath-alias])]]
      (when-not (or (keyword? classpath-aliases)
                    (and (vector? classpath-aliases)
                         (seq classpath-aliases)
                         (every? keyword? classpath-aliases)
                         (= (count classpath-aliases)
                            (count (distinct classpath-aliases)))))
        (when classpath-aliases
          (fail! "PRF runtime lock must name one or more distinct framework classpath aliases."))))
    (when-let [missing (seq (registry-source-errors repo-root registry))]
      (fail! (str "Notebook registry paths are missing: " (pr-str missing))))
    (when-not (= expected actual)
      (fail! (str "Pinned Git revisions diverge between data/notebook-runtime.edn and deps.edn: "
                  (pr-str {:runtime expected :deps-edn actual}))))
    (when (.startsWith cache-root repo-root)
      (fail! (str "Managed cache must be outside tracked sources: " cache-root)))))

(defn managed-path [key]
  (.resolve cache-root (str (name key) "/" (get-in config [:packages key :git/sha]))))
(defn external-application-path []
  (.resolve cache-root
            (str "external-applications/sew/"
                 (get-in config [:external-applications :sew :git/sha]))))
(defn external-application-package-path [key]
  (.resolve (external-application-path)
            (get-in config [:external-applications :sew :packages key])))
(defn host-profile [flags]
  (if (:external-application flags)
    (get-in config [:external-applications :sew :prf-core])
    (:prf-host config)))
(defn host-path
  ([] (host-path {}))
  ([flags]
   (.resolve cache-root (str "prf-host/" (:git/sha (host-profile flags))))))
(defn host-deps-path
  ([] (host-deps-path {}))
  ([flags]
   (let [profile-version (if (:external-application flags) "v3" "v2")]
     (.resolve cache-root
               (str "prf-host-runtime/" profile-version "/"
                    (:git/sha (host-profile flags)))))))
(defn standalone-ready-path []
  (.resolve cache-root "ready/standalone"))

(declare sha256-file)

(defn- host-local-roots [^Path host-root source-config]
  (->> (:deps source-config)
       vals
       (keep :local/root)
       (map (fn [root]
              (let [path (Paths/get (str root) (make-array String 0))
                    absolute (if (.isAbsolute path) path (.resolve host-root path))
                    absolute (.normalize absolute)]
                (when-not (.startsWith absolute host-root)
                  (throw (ex-info "PRF host local dependency escapes its pinned checkout"
                                  {:local/root root :host/root (str host-root)})))
                (str (.relativize host-root absolute)))))
       distinct
       vec))

(defn- expand-path-entries [source-config key entries]
  (letfn [(expand [value seen]
            (mapcat (fn [entry]
                      (cond
                        (string? entry) [entry]
                        (keyword? entry)
                        (do
                          (when (contains? seen entry)
                            (throw (ex-info "Cycle in PRF runtime path aliases"
                                            {:alias entry})))
                          ;; tools.deps path-data aliases are entries in
                          ;; :aliases, distinct from executable alias maps.
                          (let [nested (get-in source-config [:aliases entry])]
                            (when-not (vector? nested)
                              (throw (ex-info "PRF runtime path alias is missing or malformed"
                                              {:alias entry})))
                            (expand nested (conj seen entry))))
                        :else
                        (throw (ex-info "PRF runtime path alias contains a non-path entry"
                                        {:alias key :entry entry}))))
                    value))]
    (when-not (and (keyword? key) (vector? entries))
      (throw (ex-info "PRF runtime classpath alias paths are missing or malformed"
                      {:alias key})))
    (vec (expand entries #{key}))))

(defn host-dependency-config
  ([^Path host-root source-config]
   (host-dependency-config {} host-root source-config))
  ([flags ^Path host-root source-config]
  (let [runtime-alias-config (:classpath-alias (host-profile flags))
        runtime-alias-keys (if (keyword? runtime-alias-config)
                             [runtime-alias-config]
                             runtime-alias-config)
        _ (when-not (and (vector? runtime-alias-keys)
                         (seq runtime-alias-keys)
                         (every? keyword? runtime-alias-keys)
                         (= (count runtime-alias-keys)
                            (count (distinct runtime-alias-keys))))
            (throw (ex-info "PRF runtime lock must name distinct framework classpath aliases"
                            {:aliases runtime-alias-config})))
        runtime-aliases (mapv (fn [alias-key]
                                (let [alias (get-in source-config [:aliases alias-key])]
                                  (when-not (and (map? alias)
                                                 (or (nil? (:extra-deps alias))
                                                     (map? (:extra-deps alias))))
                                    (throw (ex-info "PRF runtime classpath alias is missing or malformed"
                                                    {:alias alias-key})))
                                  [alias-key alias]))
                              runtime-alias-keys)
        alias-paths (mapcat (fn [[alias-key alias]]
                              (expand-path-entries source-config alias-key
                                                   (or (:extra-paths alias) [])))
                            runtime-aliases)
        alias-deps (reduce (fn [deps [_ alias]]
                             (reduce-kv (fn [result coordinate dependency]
                                          (if-let [existing (get result coordinate)]
                                            (if (= existing dependency)
                                              result
                                              (throw (ex-info "PRF runtime classpath aliases declare conflicting dependencies"
                                                              {:aliases runtime-alias-keys
                                                               :coordinate coordinate
                                                               :existing existing
                                                               :incoming dependency})))
                                            (assoc result coordinate dependency)))
                                        deps
                                        (:extra-deps alias)))
                           {}
                           runtime-aliases)
        paths (->> (concat (:paths source-config) alias-paths)
                   (remove #{"."})
                   distinct
                   (mapv (fn [path]
                           (let [candidate (.normalize (.resolve host-root
                                                                  (Paths/get path (make-array String 0))))]
                             (when-not (.startsWith candidate host-root)
                               (throw (ex-info "PRF runtime path escapes its pinned checkout"
                                               {:aliases runtime-alias-keys :path path})))
                             (str (.relativize host-root candidate))))))
        source-deps (merge (:deps source-config) alias-deps)
        deps (into {}
                   (map (fn [[coordinate dependency]]
                          [coordinate
                           (if-let [local-root (:local/root dependency)]
                             (assoc dependency :local/root
                                    (let [path (Paths/get (str local-root) (make-array String 0))
                                          absolute (if (.isAbsolute path) path (.resolve host-root path))]
                                      (str (.relativize host-root (.normalize absolute)))))
                             dependency)]))
                   source-deps)]
    (cond-> {:paths paths :deps deps}
      (:mvn/repos source-config) (assoc :mvn/repos (:mvn/repos source-config))))))

(defn- managed-source-fingerprint [^Path root relative-dirs]
  (let [files (->> relative-dirs
                   (mapcat (fn [relative-dir]
                             (let [dir (.resolve root relative-dir)]
                               (when-not (Files/isDirectory dir (make-array LinkOption 0))
                                 (throw (ex-info "Pinned PRF source directory is missing"
                                                 {:directory (str dir)})))
                               (with-open [paths (Files/walk dir
                                                            (make-array java.nio.file.FileVisitOption 0))]
                                 (->> (iterator-seq (.iterator paths))
                                      (filter #(Files/isRegularFile
                                                ^Path % (into-array LinkOption [LinkOption/NOFOLLOW_LINKS])))
                                      (map #(vector (str/replace
                                                     (str (.relativize root ^Path %)) "\\" "/")
                                                    (sha256-file %)))
                                      doall)))))
                   (remove (fn [[relative-path _]]
                             (= relative-path "src/notebooks/serve.clj")))
                   (sort-by first)
                   vec)
        digest (MessageDigest/getInstance "SHA-256")]
    (apply str (map #(format "%02x" (bit-and 0xff %))
                    (.digest digest (.getBytes (pr-str files) "UTF-8"))))))

(defn- copy-host-source! [^Path host-root ^Path runtime-root relative-dir projected-roots]
  (let [host-root (.toRealPath host-root (make-array LinkOption 0))
        runtime-root (.toAbsolutePath runtime-root)
        source (.resolve host-root relative-dir)
        target (.resolve runtime-root relative-dir)
        projected-roots (mapv #(.toRealPath (.resolve host-root %)
                                            (make-array LinkOption 0))
                              projected-roots)]
    (when-not (Files/isDirectory source (make-array LinkOption 0))
      (throw (ex-info "Pinned PRF source directory is missing" {:directory (str source)})))
    (with-open [source-paths (Files/walk source
                                         (make-array java.nio.file.FileVisitOption 0))]
      (doseq [^Path source-path (iterator-seq (.iterator source-paths))]
        (let [relative (.relativize source source-path)
            target-path (.resolve target relative)
            projected-path (str/replace (str (.relativize runtime-root target-path)) "\\" "/")]
        (when-not (= projected-path "src/notebooks/serve.clj")
          (cond
            (Files/isSymbolicLink source-path)
            (let [resolved-target (.toRealPath source-path (make-array LinkOption 0))]
              (when-not (.startsWith resolved-target host-root)
                (throw (ex-info "Pinned PRF source symlink escapes its checkout"
                                {:source (str source-path)
                                 :target (str resolved-target)})))
              (when-not (some #(.startsWith resolved-target %) projected-roots)
                (throw (ex-info "Pinned PRF source symlink target is outside the selected source closure"
                                {:source (str source-path)
                                 :target (str resolved-target)})))
              nil)

            (Files/isDirectory source-path (make-array LinkOption 0))
            (when-not (Files/isDirectory target-path (make-array LinkOption 0))
              (Files/createDirectories target-path
                                       (make-array java.nio.file.attribute.FileAttribute 0)))

            (Files/isRegularFile source-path (make-array LinkOption 0))
            (do
              (Files/createDirectories (.getParent target-path)
                                       (make-array java.nio.file.attribute.FileAttribute 0))
              (Files/deleteIfExists target-path)
              (Files/copy source-path target-path
                          (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING])))

            :else
            (throw (ex-info "Pinned PRF source contains an unsupported filesystem entry"
                            {:source (str source-path)})))))))))

(defn materialize-host-dependency!
  ([] (materialize-host-dependency! {}))
  ([flags]
  (let [host-root (host-path flags)
        source-config (edn/read-string
                       (slurp (.toFile (.resolve host-root "deps.edn"))))
        runtime-config (host-dependency-config flags host-root source-config)
        runtime-root (host-deps-path flags)
        source-paths (vec (distinct (concat (:paths runtime-config)
                                            (host-local-roots host-root runtime-config))))
        expected-fingerprint (managed-source-fingerprint host-root source-paths)
        fingerprint-file (.resolve runtime-root ".source-fingerprint")]
    (Files/createDirectories runtime-root
                             (make-array java.nio.file.attribute.FileAttribute 0))
    (if (Files/exists fingerprint-file (make-array LinkOption 0))
      (let [recorded (str/trim (slurp (.toFile fingerprint-file)))
            actual (managed-source-fingerprint runtime-root source-paths)
            recorded-config (edn/read-string
                             (slurp (.toFile (.resolve runtime-root "deps.edn"))))]
        (when-not (and (= expected-fingerprint recorded)
                       (= recorded actual)
                       (= runtime-config recorded-config))
          (fail! (str "Managed PRF source projection is stale or modified at " runtime-root))))
      (do
        (doseq [source-path source-paths]
          (copy-host-source! host-root runtime-root source-path source-paths))
        (let [actual (managed-source-fingerprint runtime-root source-paths)]
          (when-not (= expected-fingerprint actual)
            (fail! (str "Managed PRF source projection failed its source fingerprint check at "
                        runtime-root)))
          (spit (.toFile fingerprint-file) (str expected-fingerprint "\n"))
          (spit (.toFile (.resolve runtime-root "deps.edn")) (pr-str runtime-config)))))
    runtime-root)))

(defn run-command! [args dir]
  (let [p (doto (ProcessBuilder. ^java.util.List (mapv str args))
            (.directory (.toFile ^Path dir))
            (.inheritIO))
        code (.waitFor (.start p))]
    (when-not (zero? code)
      (throw (ex-info "Command failed" {:command args :exit code})))
    code))

(defn command-output [args dir]
  (let [{:keys [exit out err]} (apply shell/sh (concat args [:dir (str dir)]))]
    (when-not (zero? exit)
      (throw (ex-info (str "Command failed: " (str/join " " args))
                      {:exit exit :stdout out :stderr err})))
    (str/trim out)))

(defn ensure-checkout! [git-url sha dest]
  (Files/createDirectories (.getParent ^Path dest)
                           (make-array java.nio.file.attribute.FileAttribute 0))
  (if (Files/exists dest (make-array LinkOption 0))
    (let [actual (command-output ["git" "rev-parse" "HEAD"] dest)
          remote (command-output ["git" "config" "--get" "remote.origin.url"] dest)
          changes (command-output ["git" "status" "--porcelain"] dest)]
      (when-not (= sha actual)
        (fail! (str "Managed checkout at " dest " is " actual ", expected " sha)))
      (when-not (= git-url remote)
        (fail! (str "Managed checkout origin at " dest " is " remote ", expected " git-url)))
      (when-not (empty? changes)
        (fail! (str "Managed checkout at " dest " has uncommitted changes; refusing evaluation."))))
    (do
      (run-command! ["git" "clone" "--no-checkout" "--filter=blob:none" git-url (str dest)] repo-root)
      (run-command! ["git" "-C" (str dest) "fetch" "--depth=1" "origin" sha] repo-root)
      (run-command! ["git" "-C" (str dest) "checkout" "--detach" sha] repo-root)))
  (let [actual (command-output ["git" "rev-parse" "HEAD"] dest)]
    (when-not (= sha actual)
      (fail! (str "Checkout verification failed at " dest ": " actual " != " sha))))
  dest)

(declare prefetch-dependencies! runtime-working-directory)

(defn- ensure-host-profile! [flags]
  (let [profile (host-profile flags)
        host-root (host-path flags)]
    (ensure-checkout! (:git/url profile) (:git/sha profile) host-root)
    (materialize-host-dependency! flags)
    host-root))

(defn setup! [flags]
  (validate-config!)
  (when (or (:prf-host flags) (:all flags))
    (ensure-host-profile! {:prf-host true}))
  (when (:external-application flags)
    (ensure-host-profile! {:external-application true}))
  (when (:all flags)
    (ensure-host-profile! {:external-application true}))
  (when (or (:external-application flags) (:all flags))
    (ensure-checkout! (get-in config [:external-applications :sew :git/url])
                      (get-in config [:external-applications :sew :git/sha])
                      (external-application-path)))
  (when (or (:packages flags) (:all flags))
    (doseq [[key package] (:packages config)]
      (ensure-checkout! (:git/url package) (:git/sha package) (managed-path key))))
  (when (or (:prf-host flags) (:all flags))
    (prefetch-dependencies! {:prf-host true}))
  (when (or (:external-application flags) (:all flags))
    (prefetch-dependencies! {:external-application true}))
  (when (or (:packages flags) (:all flags))
    (prefetch-dependencies! {:packages true}))
  (when (and (not (:prf-host flags))
             (not (:external-application flags))
             (not (:packages flags))
             (:standalone flags))
    (prefetch-dependencies! {}))
  (when (or (:standalone flags) (:all flags))
    (Files/createDirectories (.resolve cache-root "ready")
                             (make-array java.nio.file.attribute.FileAttribute 0))
    (spit (.toFile (standalone-ready-path)) "standalone dependency closure resolved\n"))
  (println "Managed source setup complete."))

(defn print-list! []
  (validate-config!)
  (doseq [[id entry] (sort-by (comp name key) by-id)]
    (println (format "%-42s %-18s %s" (name id)
                     (name (get-in config [:notebooks id])) (:path entry)))))

(defn parse-flags [args]
  (loop [remaining args out {}]
    (if-let [arg (first remaining)]
      (case arg
        "--with-prf-host" (recur (rest remaining) (assoc out :prf-host true))
        "--with-packages" (recur (rest remaining) (assoc out :packages true))
        "--with-external-application"
        (recur (rest remaining) (assoc out :external-application true))
        "--output" (if-let [value (second remaining)]
                     (recur (nnext remaining) (assoc out :output value))
                     (fail! "--output requires a directory"))
        (fail! (str "Unknown option: " arg)))
      out)))

(defn sha256-file [^Path path]
  (let [digest (MessageDigest/getInstance "SHA-256")
        bytes (Files/readAllBytes path)]
    (apply str (map #(format "%02x" (bit-and 0xff %)) (.digest digest bytes)))))

(defn- resolve-classpath-entry [entry base]
  (let [path (Paths/get (str entry) (make-array String 0))
        base (-> (Paths/get (str base) (make-array String 0))
                 .toAbsolutePath .normalize)]
    (-> (if (.isAbsolute path) path (.resolve base path))
        .toAbsolutePath .normalize)))

(defn normalized-classpath-entry
  ([entry] (normalized-classpath-entry entry repo-root))
  ([entry base]
  (let [absolute (resolve-classpath-entry entry base)
        gitlibs-root (Paths/get (str (System/getProperty "user.home") "/.gitlibs/libs")
                                (make-array String 0))
        m2-root (Paths/get (str (System/getProperty "user.home") "/.m2/repository")
                           (make-array String 0))]
    (cond
      (.startsWith absolute cache-root) (str "managed:" (.relativize cache-root absolute))
      (.startsWith absolute repo-root) (str "repo:" (.relativize repo-root absolute))
      (.startsWith absolute gitlibs-root) (str "gitlibs:" (.relativize gitlibs-root absolute))
      (.startsWith absolute m2-root) (str "maven:" (.relativize m2-root absolute))
      :else (str absolute)))))

(defn git-blob [^Path root file]
  (command-output ["git" "rev-parse" (str "HEAD:" file)] root))

(defn verified-fixtures!
  ([] (verified-fixtures! {}))
  ([flags]
   (into {}
         (map (fn [[path expected]]
                (let [actual (git-blob (host-path flags) path)]
                  (when-not (= expected actual)
                    (fail! (str "PRF fixture identity mismatch for " path
                                ": expected " expected ", got " actual)))
                  [path actual])))
         (:fixture-blobs (host-profile flags)))))

(defn source-revision [^Path root]
  (try
    (command-output ["git" "rev-parse" "HEAD"] root)
    (catch Exception _
      (command-output ["jj" "-R" (str root) "log" "--no-graph" "-r" "@-" "-T" "commit_id"] root))))

(declare local-deps-sdeps)

(defn prefetch-dependencies! [flags]
  (run-command!
   (cond-> ["clojure" "-Sdeps" (local-deps-sdeps flags)]
     (:external-application flags) (conj "-P" "-A:external-application")
     (not (:external-application flags)) (conj "-P"))
   (runtime-working-directory flags)))

(defn runtime-working-directory [flags]
  (if (or (:prf-host flags) (:external-application flags))
    (host-path flags)
    repo-root))

(defn- host-runtime-local-dependencies [flags]
  (let [runtime-root (host-deps-path flags)
        runtime-config (edn/read-string
                        (slurp (.toFile (.resolve runtime-root "deps.edn"))))]
    (into {}
          (keep (fn [[coordinate dependency]]
                  (when-let [root (:local/root dependency)]
                    (let [root-path (Paths/get (str root) (make-array String 0))
                          absolute (-> (if (.isAbsolute root-path)
                                        root-path (.resolve runtime-root root-path))
                                       .normalize)]
                      (when-not (.startsWith absolute runtime-root)
                        (throw (ex-info "PRF runtime local dependency escapes its projected source"
                                        {:coordinate coordinate :root root})))
                      [coordinate (assoc dependency :local/root (str absolute))])))
          (:deps runtime-config)))))

(defn local-deps-sdeps [flags]
  (let [host-required? (or (:prf-host flags) (:external-application flags))
        deps (cond-> {}
               host-required?
               (assoc 'protocol-robustness/framework {:local/root (str (host-deps-path flags))}
                      'prf/notebooks {:local/root (str repo-root)})
               (:packages flags)
               (assoc 'prf/canonical {:local/root (str (.resolve (managed-path :canonical) "clj"))}
                      'prf/pro-rata-allocation {:local/root (str (.resolve (managed-path :allocation) "clj"))})
               (:external-application flags)
               (assoc 'org.protocol-robustness/prf-sew-protocol-model
                      {:local/root (str (external-application-package-path :protocol-model))}
                      'org.protocol-robustness/prf-sew-reference-validation
                      {:local/root (str (external-application-package-path :reference-validation))}
                      'org.protocol-robustness/prf-sew-pro-rata-economics
                      {:local/root (str (external-application-package-path :pro-rata-economics))}
                      'org.protocol-robustness/prf-sew-pro-rata-slashing
                      {:local/root (str (external-application-package-path :pro-rata-slashing))}
                      'org.protocol-robustness/prf-sew-research-models
                      {:local/root (str (external-application-package-path :research-models))}
                      'org.protocol-robustness/prf-sew-yield-integration
                      {:local/root (str (external-application-package-path :yield-integration))}))
        deps (merge deps (when host-required? (host-runtime-local-dependencies flags)))
        sdeps (cond-> {:deps deps}
                host-required? (assoc :paths [])
                (:external-application flags)
                (assoc :aliases
                       {:external-application
                        {:override-deps
                         {'org.protocol-robustness/prf-core
                          {:local/root (str (host-deps-path flags))}}}}))]
    ;; Disable the host checkout's project paths and rebind its local package
    ;; roots to the verified projection. The notebook JVM keeps the checkout
    ;; as user.dir for PRF-owned relative resource reads. Add this repository
    ;; as a local dependency so its notebook sources remain available.
    (pr-str sdeps)))

(defn classpath-duplicates! [flags]
  (let [working-directory (runtime-working-directory flags)
        command (cond-> ["clojure" "-Sdeps" (local-deps-sdeps flags)]
                  (:external-application flags)
                  (into ["-Spath" "-A:external-application"])
                  (not (:external-application flags))
                  (conj "-Spath"))
        cp (command-output command working-directory)
        path-separator (re-pattern (java.util.regex.Pattern/quote java.io.File/pathSeparator))
        paths (mapv #(str (resolve-classpath-entry % working-directory))
                    (str/split cp path-separator))
        inventory (namespace-inventory paths)
        canonical-duplicates (duplicate-canonical-namespaces paths)
        source-conflicts (conflicting-notebook-source-copies inventory)]
    (when (seq canonical-duplicates)
      (fail! (str "Duplicate prf.canonical source namespaces on classpath: "
                  (pr-str canonical-duplicates))))
    (when (seq source-conflicts)
      (fail! (str "Divergent PRF notebook source copies on classpath: "
                  (pr-str source-conflicts))))
    cp))

(defn build-source-command [source flags output]
  (let [source (.toAbsolutePath ^Path source)
        code (str "(require '[nextjournal.clerk :as clerk]) "
                  (when (:external-application flags)
                    (str "(require '[resolver-sim.protocols.sew.reference-validation-extension]) "
                         "(require '[resolver-sim.protocols.sew.pro-rata.economics-extension]) "
                         "(require '[resolver-sim.protocols.sew.yield-extension]) "))
                  "(clerk/build! {:paths [\"" source "\"] :out-path \"" output "\"}) "
                  "(shutdown-agents) (System/exit 0)")
        external-model-root (when (:external-application flags)
                              (external-application-package-path :protocol-model))
        external-slashing-root (when (:external-application flags)
                                 (external-application-package-path :pro-rata-slashing))
        command (into ["clojure" "-Sdeps" (local-deps-sdeps flags)
                       (str "-J-Duser.dir=" (:resource-root flags))]
                      (concat [(str "-J-Dprf.notebooks.root=" repo-root)]
                              (when external-model-root
                                [(str "-J-Dprf.sew.model.root=" external-model-root)])
                              (when external-slashing-root
                                [(str "-J-Dprf.sew.pro-rata-slashing.root="
                                      external-slashing-root)])
                              [(if (:external-application flags)
                                 "-M:external-application"
                                 "-M")
                               "-e" code]))]
    command))

(defn build-command [id flags output]
  (let [entry (get by-id id)]
    (build-source-command (.resolve repo-root (:path entry)) flags output)))

(defn build-homepage-command [flags output]
  (build-source-command (.resolve repo-root "notebooks/index.clj") flags output))

(defn verify-output! [id out-root]
  (let [files (->> (file-seq (.toFile ^Path out-root))
                   (filter #(and (.isFile %)
                                 (or (.endsWith (.getName %) ".html")
                                     (.endsWith (.getName %) ".edn")))))
        expected-markers (case id
                           :hardening-artifact ["HARDENING EVIDENCE"]
                           :portable-canonical-package ["Portable canonical package example"]
                           :report ["Evidence Control Panel" "s04-dispute-timeout-autocancel"]
                           :canonical-framing ["Consecutive Concatenation, Made Visible"]
                           :research-lab-homepage ["PRF Research Lab"
                                                   "Manifest and use-case"
                                                   "Follow the money"
                                                   "Simulation and adversarial modelling"
                                                   "Independent research"
                                                   "Transactions and effects"]
                           [])
        expected-root (get-in config [:qualification-roots id])
        html-files (filter #(.endsWith (.getName %) ".html") files)
        edn-files (filter #(.endsWith (.getName %) ".edn") files)
        content (str/join "\n" (map slurp files))]
    (when (or (empty? html-files) (empty? edn-files))
      (fail! (str "Clerk build produced no HTML files under " out-root)))
    (doseq [expected expected-markers]
      (when-not (str/includes? content expected)
        (fail! (str "Built notebook output did not contain expected marker: " expected))))
    (when (and expected-root (not (str/includes? content expected-root)))
      (fail! (str "Built canonical output root differs from pinned expected value: " expected-root)))
    {:html-files (mapv #(.getName %) html-files)
     :edn-output-files (mapv #(.getName %) edn-files)
     :expected-markers expected-markers
     :markers-found? (every? #(str/includes? content %) expected-markers)
     :canonical/example-root expected-root
     :sha256 (into {} (map (fn [f] [(.getName f) (sha256-file (.toPath f))]) files))}))

(defn build-homepage! []
  (validate-config!)
  (ensure-checkout! (get-in config [:prf-host :git/url])
                    (get-in config [:prf-host :git/sha]) (host-path))
  (materialize-host-dependency!)
  (let [flags {:prf-host true :resource-root (host-path)}
        _ (prefetch-dependencies! flags)
        classpath (classpath-duplicates! flags)
        output (.resolve repo-root ".cache/notebooks/research-lab-homepage")
        out-root (-> output .toAbsolutePath .normalize)
        command (build-homepage-command flags out-root)]
    (run-command! command (runtime-working-directory flags))
    (let [result (verify-output! :research-lab-homepage out-root)
          host-revision (command-output ["git" "rev-parse" "HEAD"] (host-path))
          record {:notebook/id :research-lab-homepage
                  :notebook/class :prf-hosted-homepage
                  :notebook/path "notebooks/index.clj"
                  :source/revision (source-revision repo-root)
                  :source/notebook-sha256 (sha256-file (.resolve repo-root "notebooks/index.clj"))
                  :source/runner-sha256
                  (sha256-file (.resolve repo-root "src/prf/notebooks/runner.clj"))
                  :source/registry-sha256
                  (sha256-file (.resolve repo-root "data/notebooks.edn"))
                  :source/runtime-lock-sha256
                  (sha256-file (.resolve repo-root "data/notebook-runtime.edn"))
                  :prf-host/revision host-revision
                  :resource/root (normalized-classpath-entry (str (host-path)))
                  :resource/root-source-revision host-revision
                  :fixture/identities (verified-fixtures!)
                  :evaluation/status :passed
                  :evaluation/output result
                  :dependency/source-pins {:prf-host (get-in config [:prf-host :git/sha])}
                  :dependency/classpath
                  (mapv #(normalized-classpath-entry % (runtime-working-directory flags))
                        (str/split classpath
                                   (re-pattern (java.util.regex.Pattern/quote java.io.File/pathSeparator))))}]
      (Files/createDirectories (.resolve repo-root "qualifications")
                               (make-array java.nio.file.attribute.FileAttribute 0))
      (spit (.toFile (.resolve repo-root "qualifications/research-lab-homepage.edn"))
            (with-out-str (pprint/pprint record)))
      (println "Research Lab homepage build passed; record: qualifications/research-lab-homepage.edn"))))

(defn run-notebook! [id flags]
  (validate-config!)
  (let [entry (or (get by-id id) (fail! (str "Unknown notebook id: " id)))
        category (get-in config [:notebooks id])
        flags (cond-> flags
                (= category :external-application) (assoc :prf-host true))]
    (when (= category :prf-hosted)
      (when-not (:prf-host flags)
        (fail! "This notebook is PRF-hosted; opt in with --with-prf-host.")))
    (when (= category :external-application)
      (when-not (:external-application flags)
        (fail! "This notebook needs an external application profile; opt in with --with-external-application.")))
    (when (contains? #{:prf-hosted :external-application} category)
      (ensure-host-profile! flags))
    (when (= category :external-application)
      (ensure-checkout! (get-in config [:external-applications :sew :git/url])
                        (get-in config [:external-applications :sew :git/sha])
                        (external-application-path)))
    (when (= category :package-dependent)
      (when-not (:packages flags)
        (fail! "This notebook needs extracted packages; opt in with --with-packages."))
      (doseq [[key package] (:packages config)]
        (ensure-checkout! (:git/url package) (:git/sha package) (managed-path key))))
    (when (and (not (contains? #{:prf-hosted :external-application} category))
               (:prf-host flags))
      (fail! "--with-prf-host is only valid for PRF-hosted notebooks."))
    (when (and (not= category :package-dependent) (:packages flags))
      (fail! "--with-packages is only valid for package-dependent notebooks."))
    (when (and (:external-application flags)
               (not= category :external-application))
      (fail! "--with-external-application is only valid for external-application notebooks."))
    (let [resource-root (if (contains? #{:prf-hosted :external-application} category)
                          (host-path flags)
                          repo-root)
          output (or (:output flags)
                     (str (.resolve repo-root (str ".cache/notebooks/" (name id)))))
          out-root (-> (Paths/get output (make-array String 0)) .toAbsolutePath .normalize)
          flags (assoc flags :resource-root resource-root)
          _ (if (or (:prf-host flags) (:packages flags) (:external-application flags))
              (prefetch-dependencies! flags)
              (when-not (Files/exists (standalone-ready-path) (make-array LinkOption 0))
                (fail! "Run setup --standalone before notebook evaluation; setup resolves dependencies explicitly.")))
          classpath (classpath-duplicates! flags)
          command (build-command id flags out-root)]
      (run-command! command (runtime-working-directory flags))
      (let [result (verify-output! id out-root)
            record {:notebook/id id
                    :notebook/class category
                    :notebook/path (:path entry)
                    :source/revision (source-revision repo-root)
                    :source/notebook-sha256 (sha256-file (.resolve repo-root (:path entry)))
                    :source/runner-sha256
                    (sha256-file (.resolve repo-root "src/prf/notebooks/runner.clj"))
                    :source/registry-sha256
                    (sha256-file (.resolve repo-root "data/notebooks.edn"))
                    :source/runtime-lock-sha256
                    (sha256-file (.resolve repo-root "data/notebook-runtime.edn"))
                    :prf-host/revision (when (contains? #{:prf-hosted :external-application}
                                                        category)
                                         (command-output ["git" "rev-parse" "HEAD"]
                                                         (host-path flags)))
                    :resource/root (normalized-classpath-entry (str resource-root))
                    :resource/root-source-revision (when (contains? #{:prf-hosted
                                                                      :external-application}
                                                                    category)
                                                     (command-output ["git" "rev-parse" "HEAD"]
                                                                     (host-path flags)))
                    :fixture/identities (when (contains? #{:prf-hosted :external-application}
                                                         category)
                                          (verified-fixtures! flags))
                    :evaluation/status :passed
                    :evaluation/output result
                    :dependency/source-pins
                    (cond-> {}
                      (:prf-host flags)
                      (assoc :prf-host (:git/sha (host-profile flags)))
                      (:packages flags)
                      (assoc :canonical (get-in config [:packages :canonical :git/sha])
                             :allocation (get-in config [:packages :allocation :git/sha]))
                      (:external-application flags)
                      (assoc :sew-model-extensions
                             (get-in config [:external-applications :sew :git/sha])))
                    :namespace-check (when (:packages flags)
                                       {:prf.canonical :unique-on-classpath})
                    :dependency/classpath
                    (mapv #(normalized-classpath-entry % (runtime-working-directory flags))
                          (str/split classpath
                                     (re-pattern (java.util.regex.Pattern/quote java.io.File/pathSeparator))))}]
        (Files/createDirectories (.resolve repo-root "qualifications")
                                 (make-array java.nio.file.attribute.FileAttribute 0))
        (spit (.toFile (.resolve repo-root (str "qualifications/" (name id) ".edn")))
              (with-out-str (pprint/pprint record)))
        (println (str "Notebook evaluation passed: " (name id)
                      "; record: qualifications/" (name id) ".edn"))))))

(defn -main [& args]
  (validate-config!)
  (let [[command & tail] args]
    (try
      (case command
        "list" (print-list!)
        "setup" (let [options (setup-options tail)]
                  (when (:error options)
                    (fail! (str "Invalid setup options: " (pr-str options)
                                ". Use --standalone, --prf-host, --packages, --external-application, or --all.")))
                  (setup! options))
        "run" (let [[id & options] tail]
                (when-not id (fail! "Use run <notebook-id> [--with-prf-host] [--with-packages] [--with-external-application]."))
                (run-notebook! (keyword id) (parse-flags options)))
        "build-homepage" (build-homepage!)
      (fail! "Usage: prf-notebooks list | setup --standalone|--prf-host|--packages|--external-application|--all | run <id> [opt-ins] | build-homepage"))
      (finally (shutdown-agents)))))
