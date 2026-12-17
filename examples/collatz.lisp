(defun collatz-next (n)
  (if (= (mod n 2) 0)
      (/ n 2)
      (+ 1 (* 3 n))))

(defun collatz-length (n)
  (if (< n 1)
      (- 0 1)
      (if (= n 1)
          0
          (+ 1 (collatz-length (collatz-next n))))))

(defun print-num (n)
  (if (< n 0)
      (progn
        (print-char 45)
        (print-num (- 0 n)))
      (if (< n 10)
          (print-char (+ 48 n))
          (progn (print-num (/ n 10))
                 (print-char (+ 48 (mod n 10)))))))

(defun read-num ()
  (progn
    (setq n 0)
    (setq neg 0)
    (setq c (read-char))
    (if (= c 45)
        (progn
          (setq neg 1)
          (setq c (read-char)))
        0)
    (while (< 47 c)
      (progn (setq n (+ (* n 10) (- c 48)))
             (setq c (read-char))))
    (if neg (- 0 n) n)))

(print-num (collatz-length (read-num)))
