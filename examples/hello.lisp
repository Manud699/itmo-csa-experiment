(defun print-str (s)
  (progn
    (setq counter 1)
    (setq longitud (byte s 0))
    (while (< counter (+ longitud 1))
      (progn (print-char (byte s counter))
             (setq counter (+ counter 1))))))

(print-str "Hello, world!")
