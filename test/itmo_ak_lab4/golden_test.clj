(ns itmo-ak-lab4.golden-test
  "Golden tests. Each test/golden/*.yml holds a Lisp program, its input and
  the expected machine code, output and journal.
  GOLDEN_UPDATE=1 lein test rewrites the expected parts from the current
  translator and processor (to add a test, write only in_source and in_stdin)."
  (:require [clj-yaml.core :as yaml]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [itmo-ak-lab4.machine.memory :as mem]
            [itmo-ak-lab4.machine.simulator :as sim]
            [itmo-ak-lab4.translator :as translator]))

(def golden-dir "test/golden")

;; A whole journal is too big for a golden file (hello: 2000 lines).
;; It keeps the first and the last lines; in the middle, only the ticks
;; with input or output, so every IN and OUT of the program is still there.
(def journal-head 100)
(def journal-tail 20)

(defn io-line?
  "Does this journal line read IN or write OUT?"
  [line]
  (or (str/includes? line "OUT <-")
      (str/includes? line "<- IN")
      (str/includes? line "IN EOF")))

(defn short-journal
  "First journal-head lines, the I/O lines of the middle and the last
  journal-tail lines. \"...\" marks where lines were left out."
  [lines]
  (if (<= (count lines) (+ journal-head journal-tail))
    lines
    (let [middle (drop journal-head (drop-last journal-tail lines))]
      (concat (take journal-head lines)
              ["..."]
              (filter io-line? middle)
              ["..."]
              (take-last journal-tail lines)))))

(defn run-golden
  "Translate in_source, run it with in_stdin and return what came out."
  [{:keys [in_source in_stdin]}]
  (let [dir   (doto (io/file "target" "golden") .mkdirs)
        lisp  (str (io/file dir "program.lisp"))
        bin   (str (io/file dir "program.bin"))
        debug (translator/debug-path bin)]
    (spit lisp in_source)
    (translator/translate-file lisp bin)
    (let [state (sim/run-with-journal (mem/load-binary bin)
                                      in_stdin
                                      (sim/load-sources debug))]
      {:out_code    (slurp debug)
       :out_stdout  (sim/output-text state)
       :out_journal (str (str/join "\n" (short-journal (:journal state))) "\n")})))

(defn yaml-text
  "One YAML key with a literal block: key: | and the lines indented by 2.
  |- means the text has no newline at the end."
  [key text]
  (if (= text "")
    (str key ": \"\"\n")
    (str key ": "
         (if (str/ends-with? text "\n") "|" "|-")
         "\n"
         (str/join (for [line (str/split-lines text)]
                     (if (= line "")
                       "\n"
                       (str "  " line "\n")))))))

(defn golden-yaml
  "The whole golden file, keys in a fixed order."
  [golden]
  (str (yaml-text "in_source" (:in_source golden))
       (yaml-text "in_stdin" (:in_stdin golden))
       (yaml-text "out_code" (:out_code golden))
       (yaml-text "out_stdout" (:out_stdout golden))
       (yaml-text "out_journal" (:out_journal golden))))

(defn golden-files []
  (sort (filter #(str/ends-with? (.getName %) ".yml")
                (file-seq (io/file golden-dir)))))

(deftest golden-test
  (doseq [file (golden-files)]
    (let [expected (yaml/parse-string (slurp file))
          actual   (run-golden expected)]
      (if (System/getenv "GOLDEN_UPDATE")
        (spit file (golden-yaml (merge expected actual)))
        (testing (.getName file)
          (is (= (:out_code expected) (:out_code actual)))
          (is (= (:out_stdout expected) (:out_stdout actual)))
          (is (= (:out_journal expected) (:out_journal actual))))))))
