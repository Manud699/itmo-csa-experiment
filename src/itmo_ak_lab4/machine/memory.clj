(ns itmo-ak-lab4.machine.memory
  "MEMORY: 64 KB, one byte (0..255) per address. Words are little endian:
  the lowest byte goes to the lowest address."
  (:require [clojure.java.io :as io]
            [itmo-ak-lab4.isa :as isa]))

(def ^:const mem-size 0x10000)

(defn mask-addr
  "Addresses have 16 bits: -252 becomes 0xFF04."
  [addr]
  (bit-and addr 0xFFFF))

(defn init-memory
  []
  (vec (repeat mem-size 0)))

(defn read-byte
  [mem addr]
  (get mem (mask-addr addr)))

(defn write-byte
  [memory addr byte]
  (assoc memory (mask-addr addr) (bit-and byte 0xFF)))

(defn write-bytes
  "Store a sequence of bytes in memory, starting at start-addr."
  [mem start-addr bs]
  (loop [m mem
         addr start-addr
         remaining bs]
    (if (empty? remaining)
      m
      (recur (write-byte m addr (first remaining))
             (inc addr)
             (rest remaining)))))

(defn read-word
  "Read 4 bytes, little endian. Returns 0..0xFFFFFFFF (unsigned)."
  [mem addr]
  (let [b0 (read-byte mem addr)
        b1 (read-byte mem (+ addr 1))
        b2 (read-byte mem (+ addr 2))
        b3 (read-byte mem (+ addr 3))]
    (bit-or b0
            (bit-shift-left b1 8)
            (bit-shift-left b2 16)
            (bit-shift-left b3 24))))

(defn write-word
  "Write 4 bytes, little endian."
  [mem addr word]
  (write-bytes mem addr (isa/word->bytes word)))

(defn load-binary
  "Read a .bin file and load it into a new memory, starting at code-start.
  Java bytes are signed (-128..127); write-byte cuts them to 0..255."
  [path]
  (let [raw-bytes (java.nio.file.Files/readAllBytes (.toPath (io/file path)))]
    (write-bytes (init-memory) isa/code-start raw-bytes)))

(comment
  (def m (load-binary "examples/hi.bin"))
  (map #(format "%02X" %) (subvec m 0 20)))
