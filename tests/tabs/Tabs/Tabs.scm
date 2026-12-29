; The main tab uses a record type, a macro, a variable and procedures from the other tabs.
(import (processing))
(define balls (list (make-ball 1 2) (make-ball 3 4)))
(define (setup) (display (total balls)) (display " ") (display (twice 21)) (newline) (oops balls))
