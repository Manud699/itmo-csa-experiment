(defun read-num ()
  (progn
    (setq c (read-char))
    (while (< c 48)
      (setq c (read-char)))
    (setq num 0)
    (while (< 47 c)
      (progn
        (setq num (+ (* num 10) (- c 48)))
        (setq c (read-char))))
    num))

(defun print-num (n)
  (if (< n 10)
      (print-char (+ 48 n))
      (progn
        (print-num (/ n 10))
        (print-char (+ 48 (mod n 10))))))

(defun read-array (arr)
  (progn
    (setq len (read-num))
    (set-byte arr 0 len)
    (setq i 1)
    (while (< i (+ len 1))
      (progn
        (set-byte arr i (read-num))
        (setq i (+ i 1))))))

(defun sort-array (arr)
  (progn
    (setq len (byte arr 0))
    (setq i 1)
    (while (< i len)
      (progn
        (setq j 1)
        (while (< j (+ (- len i) 1))
          (progn
            (setq a (byte arr j))
            (setq b (byte arr (+ j 1)))
            (if (< b a)
                (progn
                  (set-byte arr j b)
                  (set-byte arr (+ j 1) a))
                0)
            (setq j (+ j 1))))
        (setq i (+ i 1))))))

(defun print-array (arr)
  (progn
    (setq len (byte arr 0))
    (setq i 1)
    (while (< i (+ len 1))
      (progn
        (if (< 1 i)
            (print-char 32)
            0)
        (print-num (byte arr i))
        (setq i (+ i 1))))))

(setq data "                                ")
(read-array data)
(sort-array data)
(print-array data)
