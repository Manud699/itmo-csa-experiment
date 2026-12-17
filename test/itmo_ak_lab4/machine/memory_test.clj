(ns itmo-ak-lab4.machine.memory-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [itmo-ak-lab4.machine.memory :as mem]))

(deftest init-and-bytes-test
  (let [m (mem/init-memory)]
    (is (= 0x10000 (count m)))
    (is (= 0 (mem/read-byte m 0x0000)))
    (testing "write-byte keeps low 8 bits and wraps 16-bit addresses"
      (let [m1 (mem/write-byte m 0x0010 0x1AB)
            m2 (mem/write-byte m1 -1 0xFF)]
        (is (= 0xAB (mem/read-byte m1 0x0010)))
        (is (= 0xFF (mem/read-byte m2 0xFFFF)))))))

(deftest word-little-endian-test
  (let [m (mem/write-word (mem/init-memory) 0x0100 0x12345678)]
    (testing "lowest byte sits at the lowest address"
      (is (= 0x78 (mem/read-byte m 0x0100)))
      (is (= 0x56 (mem/read-byte m 0x0101)))
      (is (= 0x34 (mem/read-byte m 0x0102)))
      (is (= 0x12 (mem/read-byte m 0x0103))))
    (is (= 0x12345678 (mem/read-word m 0x0100)))))

(deftest load-binary-test
  (let [dir (doto (io/file (System/getProperty "java.io.tmpdir") "memory-test") .mkdirs)
        bin (io/file dir "sample.bin")]
    (with-open [out (io/output-stream bin)]
      (.write out (byte-array [(unchecked-byte 0x48) 0x00 0x10 0x10])))
    (let [m (mem/load-binary (str bin))]
      (is (= 0x10100048 (mem/read-word m 0x0000))))))
