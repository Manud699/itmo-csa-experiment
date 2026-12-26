(ns itmo-ak-lab4.machine.cu
  "ControlUnit (docs/schemes/cu_risc.txt): mPC, MUX_COND, JUMP LOGIC and the tick."
  (:require [itmo-ak-lab4.machine.datapath :as dp]
            [itmo-ak-lab4.machine.microcode :as mc]))

(defn init-cu
  [memory input-bytes]
  {:dp           (dp/init-datapath memory input-bytes)
   :mpc          0
   :halted?      false
   :stop-reason  nil
   :ticks        0
   :instructions 0})

(defn mux-cond
  [sel-cond flags]
  (case sel-cond
    :z      (:z flags)
    :eq-in  (:eq-in flags)
    :eq-out (:eq-out flags)
    false))

(defn jump-logic
  "JUMP LOGIC + MUX_mPC: the address of the next microinstruction.
  :branch goes to next-addr when the condition (inverted if inv) is true,
  otherwise to mPC+1. :map takes the opcode from DOUT[31:24] (MAP ROM)."
  [mpc row flags]
  (let [cond-val (mux-cond (:sel-cond row) flags)
        take? (if (:inv row) (not cond-val) cond-val)]
    (case (:next row)
      :fetch    0
      :inc      (inc mpc)
      :jump     (:next-addr row)
      :map      (get mc/map-rom (dp/ir-opcode (:dout flags)))
      :branch   (if take? (:next-addr row) (inc mpc)))))

(defn tick
  "One tick = one microinstruction. Stops on halt or when IN 0xFF00 is read
  with an empty input buffer (then the DataPath is not changed).
  processor-state is the map built by init-cu: the DataPath (:dp), the mPC (:mpc),
  the counters (:ticks, :instructions) and the stop flags (:halted?,
  :stop-reason). Returns that map as it is after the tick."
  [processor-state]
  (let [mpc      (:mpc processor-state)
        row      (get mc/microprogram-memory mpc)
        res      (dp/step (:dp processor-state) (:signals row))
        reason   (cond
                   (:halt row)     :halt
                   (:in-empty res) :input-empty
                   :else           nil)
        next-mpc (if reason mpc (jump-logic mpc row res))]
    {:dp           (if (:in-empty res) (:dp processor-state) (:dp res))
     :mpc          next-mpc
     :halted?      (some? reason)
     :stop-reason  reason
     :ticks        (inc (:ticks processor-state))
     :instructions (if (= :map (:next row))
                     (inc (:instructions processor-state))
                     (:instructions processor-state))}))

(def default-tick-limit
  "Safety limit: a program that never stops is cut here."
  1000000)

(defn run
  "Reset the processor and repeat tick until it stops (halt or empty input)
  or until tick-limit ticks. input is a string."
  ([memory input]
   (run memory input default-tick-limit))
  ([memory input tick-limit]
   (loop [processor-state (init-cu memory (map int input))]
     (cond
       (:halted? processor-state)
       processor-state

       (>= (:ticks processor-state) tick-limit)
       (assoc processor-state :halted? true :stop-reason :tick-limit)

       :else
       (recur (tick processor-state))))))
