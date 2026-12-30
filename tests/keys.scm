;; key and mouse callbacks see the event they are called for, not the one before
(import (processing))
(define seen '())
(define (note! x) (set! seen (cons x seen)))
(define (key-pressed) (note! (list key key-code (eqv? key CODED) (eqv? key-code LEFT))))
(define (mouse-pressed) (note! (list mouse-x mouse-button)))
(define (mouse-wheel e) (note! (get-count e)))
;; py: (globals().update(M=__import__('types').SimpleNamespace(key='a', key_code=65, mouse_x=5.0, mouse_y=6.0, pmouse_x=4.0, pmouse_y=6.0, mouse_is_pressed=True, mouse_button='right', mouse_wheel=0), key='z', key_code=90, mouse_x=1.0, mouse_button=None), globals().update(_gfx=lambda: M), _scm_wrap(globals()))[2] is None
;; py: (key_pressed(), _show(seen))[1] == '((a 65 #f #f))' and key == 'z'
;; py: (M.__dict__.update(key=None, key_code=263), key_pressed(), _show(seen.car if hasattr(seen, 'car') else seen[0]))[2] == '(65535 263 #t #t)'
;; py: (mouse_pressed(), _show(seen.car if hasattr(seen, 'car') else seen[0]))[1] == '(5 right)' and mouse_button is None
