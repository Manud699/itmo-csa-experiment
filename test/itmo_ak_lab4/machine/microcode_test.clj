(ns itmo-ak-lab4.machine.microcode-test
  (:require [clojure.test :refer [deftest is testing]]
            [itmo-ak-lab4.isa :as isa]
            [itmo-ak-lab4.machine.microcode :as mc]))

(deftest microprogram-structure-test
  (testing "microprogram-memory is a vector of pure data maps with every field"
    (is (vector? mc/microprogram-memory))
    (doseq [row mc/microprogram-memory]
      (is (= (set (keys mc/default-row)) (set (keys row))))
      (is (= (set (keys mc/default-signals)) (set (keys (:signals row)))))
      (is (not-any? fn? (vals row)))
      (is (not-any? fn? (vals (:signals row)))))))

(deftest map-rom-and-targets-test
  (let [n (count mc/microprogram-memory)
        opcodes (set (map :opcode (vals isa/instructions)))]
    (testing "map-rom covers all 22 instructions and points inside the ROM"
      (is (= opcodes (set (keys mc/map-rom))))
      (doseq [addr (vals mc/map-rom)]
        (is (<= 0 addr (dec n)))))
    (testing "every jump/branch target points inside the ROM"
      (doseq [row mc/microprogram-memory]
        (is (<= 0 (:next-addr row) (dec n)))
        (when (= :branch (:next row))
          (is (contains? #{:z :eq-in :eq-out} (:sel-cond row))))))))
