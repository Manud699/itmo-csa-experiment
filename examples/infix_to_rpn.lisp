(defun print-str (s)
  (progn
    (setq i 1)
    (setq len (byte s 0))
    (while (< i (+ len 1))
      (progn
        (print-char (byte s i))
        (setq i (+ i 1))))))

(defun is-digit (c)
  (if (< 47 c)
      (< c 58)
      0))

(defun prec (op)
  (if (= op 43)
      1
      (if (= op 45)
          1
          (if (= op 42)
              2
              (if (= op 47)
                  2
                  0)))))

(defun out-push (ch)
  (progn
    (setq out-len (+ out-len 1))
    (set-byte out out-len ch)))

(defun out-sep ()
  (if (< 0 out-len)
      (out-push 32)
      0))

(defun out-token (ch)
  (progn
    (out-sep)
    (out-push ch)))

(defun op-push (op)
  (progn
    (setq op-top (+ op-top 1))
    (set-byte stack op-top op)))

(defun op-peek ()
  (byte stack op-top))

(defun op-pop ()
  (progn
    (setq popped (byte stack op-top))
    (setq op-top (- op-top 1))
    popped))

(defun should-pop (op)
  (if (< 0 op-top)
      (< (- (prec op) 1) (prec (op-peek)))
      0))

(defun close-paren ()
  (progn
    (while (if (< 0 op-top) (= (= (op-peek) 40) 0) 0)
      (out-token (op-pop)))
    (if (< 0 op-top)
        (op-pop)
        (setq err 1))))

(setq stack "SSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSSS")
(setq out "OOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOOO")
(setq op-top 0)
(setq out-len 0)
(setq err 0)

(setq c (read-char))
(while (if (= err 0) (= (= c 10) 0) 0)
  (if (if (= c 32) 1 (= c 13))
      (setq c (read-char))
      (if (is-digit c)
          (progn
            (out-sep)
            (while (is-digit c)
              (progn
                (out-push c)
                (setq c (read-char)))))
          (if (= c 40)
              (progn
                (op-push 40)
                (setq c (read-char)))
              (if (= c 41)
                  (progn
                    (close-paren)
                    (setq c (read-char)))
                  (if (< 0 (prec c))
                      (progn
                        (while (should-pop c)
                          (out-token (op-pop)))
                        (op-push c)
                        (setq c (read-char)))
                      (setq err 1)))))))

(while (if (= err 0) (< 0 op-top) 0)
  (progn
    (setq top-op (op-pop))
    (if (= top-op 40)
        (setq err 1)
        (out-token top-op))))

(if err
    (print-str "-1")
    (progn
      (set-byte out 0 out-len)
      (print-str out)))
