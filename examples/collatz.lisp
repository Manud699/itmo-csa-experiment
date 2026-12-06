(defun collatz-next (n)
  (if (= (mod n 2) 0)
      (/ n 2)
      (+ 1 (* 3 n))))

(defun collatz-length (n)
  (if (= n 1)
      0
      (+ 1 (collatz-length (collatz-next n)))))

(defun print-num (n)
  (if (< n 10)
      (print-char (+ 48 n))
      (progn (print-num (/ n 10))
             (print-char (+ 48 (mod n 10))))))

(defun read-num ()
  (progn
    (setq n 0)
    (setq c (read-char))
    (while (< 47 c)
      (progn (setq n (+ (* n 10) (- c 48)))
             (setq c (read-char))))
    n))

(print-num (collatz-length (read-num)))
