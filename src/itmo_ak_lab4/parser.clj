(ns itmo-ak-lab4.parser)

(defn tokenize
  "Splits the source text into a list of tokens."
  [text]
  (re-seq #"[()]|\"[^\"]*\"|[^\s()\"]+" text))

(defn parse-atom
  "Turns one token into a number, a string or a symbol."
  [token]
  (cond
    (parse-long token) (parse-long token)
    (.startsWith token "\"") (subs token 1 (dec (count token)))
    :else (symbol token)))

(defn read-form
  "Reads one form from the tokens. Returns [form remaining-tokens]."
  [tokens]
  (let [[token & remaining] tokens]
    (cond
      (= token "(")
      (loop [items []
             ts    remaining]
        (if (= (first ts) ")")
          [(apply list items) (rest ts)]
          (let [[form ts-after] (read-form ts)]
            (recur (conj items form) ts-after))))
      (= token ")")
      (throw (ex-info "Unexpected )" {}))
      :else
      [(parse-atom token) remaining])))

(defn parse
  "Parses the whole program text into a vector of forms."
  [text]
  (loop [forms []
         ts    (tokenize text)]
    (if (empty? ts)
      forms
      (let [[form ts-after] (read-form ts)]
        (recur (conj forms form) ts-after)))))
