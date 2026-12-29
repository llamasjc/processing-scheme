;; mouse positions are whole numbers, so they can be used as an index
(import (processing))
(define v (vector 10 20 30 40))
(define (pick) (vector-ref v mouse-x))
(define (put) (vector-set! v mouse-y 99) v)
(define (moved) (- mouse-x pmouse-x))
(define (half) (/ mouse-x 2))
(define (own mouse-x) (* mouse-x 2))
;; py: (globals().update(mouse_x=2.0, mouse_y=1.0, pmouse_x=1.6), pick())[1] == 30
;; py: put() == [10, 99, 30, 40]
;; py: moved() == 1
;; py: half() == 1
;; py: own(1.5) == 3.0
