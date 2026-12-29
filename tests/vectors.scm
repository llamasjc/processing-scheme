; PVector: always three numbers, and the methods that change a vector return it.
(define (xyz v) (list (vec-x v) (vec-y v) (vec-z v)))
(define (x1) (xyz (add (PVector 1 2) (PVector 1 2 3))))
(define (x2) (xyz (mult (normalize (PVector 0 4)) 10)))
(define (x3) (let ((v (PVector 1 2))) (sub v 1 1) (xyz v)))
(define (x4) (let* ((v (PVector 1 2)) (w (copy v))) (mult w 5) (append (xyz v) (xyz w))))
(define (x5) (xyz (div (PVector 2 4 6) 2)))
(define (x6) (xyz (normalize (PVector 0 0))))
(define (x7) (xyz (lerp (PVector 0 0) (PVector 10 20) 0.5)))
(define (x8) (xyz (cross (PVector 1 0) (PVector 0 1))))
(define (x9) (list (dist (PVector 1 2) (PVector 4 6)) (dot (PVector 1 2) (PVector 3 4)) (lerp 0 10 0.5)))
(define (x10) (mag (random2-d)))
(define (x11) (xyz (set (PVector 1 2 3) 7 8)))
(define (x12) (mag (limit (PVector 30 40) 5)))
(define (x13) (mag (set-mag (PVector 3 4) 2)))
(define (x14) (angle-between (PVector 1 0) (PVector 0 1)))
(define (x15) (normalize 5))
;; py: x1() == [2.0, 4.0, 3.0]
;; py: x2() == [0.0, 10.0, 0.0]
;; py: x3() == [0.0, 1.0, 0.0]
;; py: x4() == [1.0, 2.0, 0.0, 5.0, 10.0, 0.0]
;; py: x5() == [1.0, 2.0, 3.0]
;; py: x6() == [0.0, 0.0, 0.0]
;; py: x7() == [5.0, 10.0, 0.0]
;; py: x8() == [0.0, 0.0, 1.0]
;; py: x9() == [5.0, 11.0, 5.0]
;; py: abs(x10() - 1) < 1e-5
;; py: x11() == [7.0, 8.0, 0.0]
;; py: abs(x12() - 5) < 1e-5
;; py: abs(x13() - 2) < 1e-5
;; py: abs(x14() - 1.5707963) < 1e-5
;; py: err_of(lambda: x15()) == 'normalize: needs a vector as its first argument, got 5'
