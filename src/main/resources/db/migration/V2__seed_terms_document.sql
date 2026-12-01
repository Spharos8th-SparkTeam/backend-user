-- 약관 기준 4건. 로컬 더미 회원은 넣지 않는다.

SET NAMES utf8mb4;

INSERT INTO terms_document (
  terms_uuid, terms_code, version_label, title, content_url, required_flag, effective_at
) VALUES
  ('a1000001-0000-4000-8000-000000000001', 'SERVICE', '2026-01', '서비스 이용약관', 'https://cdn.respark.local/terms/service-2026-01.html', 1, '2026-01-01 00:00:00.000000'),
  ('a1000001-0000-4000-8000-000000000002', 'PRIVACY', '2026-01', '개인정보 수집 및 이용', 'https://cdn.respark.local/terms/privacy-2026-01.html', 1, '2026-01-01 00:00:00.000000'),
  ('a1000001-0000-4000-8000-000000000003', 'PAYMENT', '2026-01', '안전결제 이용약관', 'https://cdn.respark.local/terms/payment-2026-01.html', 1, '2026-01-01 00:00:00.000000'),
  ('a1000001-0000-4000-8000-000000000004', 'MARKETING', '2026-01', '마케팅 목적 개인정보 수집 및 이용', 'https://cdn.respark.local/terms/marketing-2026-01.html', 0, '2026-01-01 00:00:00.000000');
