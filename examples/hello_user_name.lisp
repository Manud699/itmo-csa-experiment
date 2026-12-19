(defun print-str (s)
  (progn
    (setq i 1)
    (setq len (byte s 0))
    (while (< i (+ len 1))
      (progn
        (print-char (byte s i))
        (setq i (+ i 1))))))

(defun read-line (buf)
  (progn
    (setq len 0)
    (setq c (read-char))
    (while (< 31 c)
      (progn
        (setq len (+ len 1))
        (set-byte buf len c)
        (setq c (read-char))))
    (set-byte buf 0 len)))

(print-str "Cual es tu nombre?")
(print-char 10)
(setq name "                                ")
(read-line name)
(print-str "Hola, ")
(print-str name)
(print-char 33)
