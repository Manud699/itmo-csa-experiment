(defun hex-val (c)
  (if (< c 58)
      (- c 48)
      (if (< c 97)
          (- c 55)
          (- c 87))))

(defun read-hex32 ()
  (progn
    (setq ch (read-char))
    (while (< ch 48)
      (setq ch (read-char)))
    (setq val (hex-val ch))
    (setq i 1)
    (while (< i 8)
      (progn
        (setq val (+ (* val 16) (hex-val (read-char))))
        (setq i (+ i 1))))
    val))

(defun print-hex-digit (d)
  (if (< d 10)
      (print-char (+ 48 d))
      (print-char (+ 55 d))))

(defun print-hex-n (val digits)
  (if (= digits 1)
      (print-hex-digit (mod val 16))
      (progn
        (print-hex-n (/ val 16) (- digits 1))
        (print-hex-digit (mod val 16)))))

(defun print-hex32 (n)
  (progn
    (setq base28 (* 16384 16384))
    (setq bit31 (* 8 base28))
    (if (< n 0)
        (progn
          (setq u (- n bit31))
          (setq top (+ 8 (/ u base28)))
          (setq rest7 (mod u base28)))
        (progn
          (setq top (/ n base28))
          (setq rest7 (mod n base28))))
    (print-hex-digit top)
    (print-hex-n rest7 7)))

(setq a-hi (read-hex32))
(setq a-lo (read-hex32))
(setq b-hi (read-hex32))
(setq b-lo (read-hex32))
(setq sum-lo (+ a-lo b-lo))
(setq carry (<u sum-lo a-lo))
(setq sum-hi (+ (+ a-hi b-hi) carry))
(print-hex32 sum-hi)
(print-hex32 sum-lo)
