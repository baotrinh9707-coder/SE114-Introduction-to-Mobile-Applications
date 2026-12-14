-- Update only the dedicated Android demo fixtures.
WITH products(n, category, title, description, price, photo) AS (
    VALUES
        (1, 'VEHICLES', 'Xe đạp đua Zullo',
         'Xe đạp khung thép dành cho đường phố. Khung và phanh còn hoạt động tốt. Bạn có thể xem và thử xe trước khi quyết định.',
         2450000, 'bicycle'),
        (2, 'ELECTRONICS', 'Máy pha cà phê De’Longhi',
         'Máy pha espresso dùng tại nhà. Đã vệ sinh và kiểm tra vòi hơi.',
         850000, 'coffee'),
        (3, 'HOUSEHOLD', 'Ghế làm việc Herman Miller',
         'Ghế lưới thoáng, chỉnh được chiều cao và có bánh xe.',
         1900000, 'chair'),
        (4, 'HOUSEHOLD', 'Trầu bà Monstera',
         'Cây lá xẻ kèm chậu. Thích hợp đặt ở nơi có ánh sáng gián tiếp.',
         250000, 'plant')
)
UPDATE listings l
SET category_id = c.id,
    title = p.title,
    description = p.description,
    price = p.price,
    condition = 'USED',
    accept_offers = true,
    created_at = now() - make_interval(mins => p.n),
    published_at = now() - make_interval(mins => p.n)
FROM products p JOIN categories c ON c.code = p.category
WHERE l.id = ('20000000-0000-4000-8000-' || lpad(p.n::text, 12, '0'))::uuid;

-- Keep the photographed sample items visible before the plain seed rows.
UPDATE listings
SET created_at = now() - interval '1 hour' - make_interval(mins => n),
    published_at = now() - interval '1 hour' - make_interval(mins => n)
FROM generate_series(5, 20) AS fixtures(n)
WHERE listings.id = ('20000000-0000-4000-8000-' || lpad(n::text, 12, '0'))::uuid;

UPDATE listing_images i
SET thumb_key = 'demo/android/' || photo.name || '.jpg',
    large_key = 'demo/android/' || photo.name || '.jpg'
FROM (VALUES (1,'bicycle'), (2,'coffee'), (3,'chair'), (4,'plant')) AS photo(n,name)
WHERE i.id = ('30000000-0000-4000-8000-' || lpad(photo.n::text, 12, '0'))::uuid;
