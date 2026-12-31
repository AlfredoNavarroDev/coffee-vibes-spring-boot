-- Two sample photos were removed from Unsplash and returned 404. Matching by the old URL keeps
-- any image an administrator has changed since.
UPDATE "Product"
SET "imageUrl" = 'https://images.unsplash.com/photo-1559525839-b184a4d698c7'
WHERE "imageUrl" = 'https://images.unsplash.com/photo-1514432324607-a09d9b4aefda';

UPDATE "Product"
SET "imageUrl" = 'https://images.unsplash.com/photo-1572490122747-3968b75cc699'
WHERE "imageUrl" = 'https://images.unsplash.com/photo-1525803377221-718e83daef4f';
