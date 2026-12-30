# 3D

`(size w h P3D)` draws in 3D, with the coordinates of Processing's P3D: `y` goes down the screen, and positive `z` comes toward you. The picture at `z` 0 is the same as in 2D. Every example is checked by `scripts/doctest.py`.

```scheme
(define (setup) (size 200 200 P3D))
(define (draw)
  (background 0) (no-stroke)
  (fill 255 0 0) (rect 20 20 40 40)
  (translate 100 150 0) (fill 0 200 0) (box 40)
  (translate 0 0 -400) (fill 0 0 255) (box 160))
;; pixel 40 40 => 255 0 0
;; pixel 100 150 => 0 200 0
;; pixel 75 128 => 0 0 255
;; pixel 40 160 => 0 0 0
```

## Edges

Shapes have edges in the stroke color. With `no-fill` only the edges are drawn.

```scheme
(define (setup) (size 200 200 P3D))
(define (draw)
  (background 0) (no-fill) (stroke 255 200 0) (stroke-weight 8)
  (line 10 180 0 190 180 -100)
  (translate 100 90 -40) (box 80))
;; region 50 80 30 20 has 255 200 0
;; region 90 155 20 14 has 255 200 0
;; pixel 100 90 => 0 0 0
```

## Cameras

`camera` takes the eye, the point it looks at, and the up direction, and stays until it is set again. `(camera)` goes back to the default, and can follow another camera in the same frame, for example to draw a score over a 3D scene.

```scheme
(define (setup) (size 200 200 P3D))
(define (draw)
  (background 0) (no-stroke)
  (camera 100 100 900 100 100 0 0 1 0)
  (fill 255 0 0) (rect 0 0 200 200)
  (camera)
  (fill 0 200 0) (rect 10 10 40 40))
;; pixel 30 30 => 0 200 0
;; pixel 100 100 => 255 0 0
;; pixel 180 180 => 0 0 0
```

Between `begin-camera` and `end-camera`, `translate` and `rotate-x` move the world in front of the camera.

```scheme
(define (setup) (size 200 200 P3D))
(define (draw)
  (background 0) (no-stroke)
  (begin-camera) (camera) (translate 50 0 0) (end-camera)
  (fill 255 0 0) (rect 20 20 40 40))
;; pixel 90 40 => 255 0 0
;; pixel 30 40 => 0 0 0
```

`(ortho)` draws without perspective, so a box keeps its size at any distance.

```scheme
(define (setup) (size 200 200 P3D))
(define (draw)
  (background 0) (no-stroke) (ortho)
  (translate 100 100 -300) (fill 0 0 255) (box 80)
  (translate 0 0 200) (fill 255 200 0) (box 40))
;; pixel 100 100 => 255 200 0
;; pixel 65 65 => 0 0 255
;; pixel 50 50 => 0 0 0
```

## Drawing into a buffer

`(create-graphics w h P3D)` makes a buffer with its own camera. Its functions take the buffer first.

```scheme
(define pg #f)
(define (setup) (size 200 200) (set! pg (create-graphics 100 100 P3D)))
(define (draw)
  (background 0)
  (begin-draw pg)
  (background pg 0 0 90) (no-stroke pg) (fill pg 255 0 0)
  (translate pg 50 30 0) (box pg 30)
  (end-draw pg)
  (image pg 100 0))
;; pixel 150 30 => 255 0 0
;; pixel 150 80 => 0 0 90
;; pixel 50 50 => 0 0 0
```
