(setq i 0)
(while (< i 10)
  (progn (print-char (+ 48 i))
         (setq i (+ i 1))))
