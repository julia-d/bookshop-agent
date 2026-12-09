-- Seed data (SPEC 6.7). The shop, its people and its books are fictional.
-- MERGE ... KEY makes this safe to run on every start. Timestamps are relative to now,
-- so "last scan 6 days ago" and "delivered 2 days ago" stay true for the demo.

MERGE INTO customer (id, name, email) KEY (id) VALUES
    ('maya',   'Maya Chen',     'maya.chen@example.com'),
    ('daniel', 'Daniel Brooks', 'daniel.brooks@example.com'),
    ('priya',  'Priya Nair',    'priya.nair@example.com');

MERGE INTO book (id, title, category, price) KEY (id) VALUES
    ('clouds-curious-kids',    'Clouds for Curious Kids',               'KIDS',      12.99),
    ('stars-small-explorers',  'Stars for Small Explorers',             'KIDS',      13.49),
    ('tiny-engineers',         'Tiny Engineers: Bridges & Towers',      'EDUCATION', 15.99),
    ('first-science-lab',      'My First Science Lab',                  'SCIENCE',    9.99),
    ('friendly-home-networks', 'The Friendly Guide to Home Networks',   'IT',        24.50);

-- Orders: insert missing rows, but on later starts refresh only the timestamps. Status and
-- address are never overwritten, so an approved cancel or address change survives a restart.
MERGE INTO customer_order t
USING (VALUES
    ('AA-1042', 'maya',   'DELAYED',    DATEADD('DAY', -9, CURRENT_TIMESTAMP),  CAST(NULL AS TIMESTAMP),
        '14 Willow Lane, Brookfield'),
    ('AA-1043', 'maya',   'DELIVERED',  DATEADD('DAY', -6, CURRENT_TIMESTAMP),  DATEADD('DAY', -2, CURRENT_TIMESTAMP),
        '14 Willow Lane, Brookfield'),
    ('AA-1044', 'daniel', 'PROCESSING', DATEADD('DAY', -1, CURRENT_TIMESTAMP),  CAST(NULL AS TIMESTAMP),
        'Hillside Primary School, 3 Orchard Road, Marlow Green'),
    ('AA-1045', 'priya',  'SHIPPED',    DATEADD('DAY', -3, CURRENT_TIMESTAMP),  CAST(NULL AS TIMESTAMP),
        '7 Harbour View, Flat 2, Eastport')
) AS s (id, customer_id, status, ordered_at, delivered_at, address)
ON t.id = s.id
WHEN MATCHED THEN
    UPDATE SET ordered_at = s.ordered_at, delivered_at = s.delivered_at
WHEN NOT MATCHED THEN
    INSERT (id, customer_id, status, ordered_at, delivered_at, address)
    VALUES (s.id, s.customer_id, s.status, s.ordered_at, s.delivered_at, s.address);

MERGE INTO order_line (order_id, book_id, qty) KEY (order_id, book_id) VALUES
    ('AA-1042', 'clouds-curious-kids',    1),
    ('AA-1042', 'stars-small-explorers',  1),
    ('AA-1043', 'tiny-engineers',         1),
    ('AA-1044', 'first-science-lab',      12),
    ('AA-1045', 'friendly-home-networks', 1);

MERGE INTO shipment (order_id, carrier, tracking_no, last_event, last_event_at, eta) KEY (order_id) VALUES
    ('AA-1042', 'Parcelway', 'PW-88231407', 'Arrived at regional sorting centre',
        DATEADD('DAY', -6, CURRENT_TIMESTAMP), DATEADD('DAY', 2, CURRENT_DATE)),
    ('AA-1043', 'Parcelway', 'PW-88231988', 'Delivered to front door',
        DATEADD('DAY', -2, CURRENT_TIMESTAMP), NULL),
    ('AA-1045', 'SwiftPost', 'SP-55019234', 'Out for delivery',
        DATEADD('HOUR', -5, CURRENT_TIMESTAMP), CURRENT_DATE);
