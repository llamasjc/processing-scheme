(define-record-type ball (make-ball x y) ball? (x ball-x) (y ball-y))
(define-syntax twice (syntax-rules () ((_ e) (* 2 e))))
(define (total bs) (apply + (map ball-y bs)))
