-- 목록에서 마지막으로 확인한 시각. 상태(진행 중·종료)를 언제까지 확인했는지 나타낸다.
ALTER TABLE deal ADD COLUMN last_seen_at TIMESTAMP WITH TIME ZONE;
-- 상세 페이지를 정상 확인한 시각과 실패 횟수. 확인하지 못한 글만 제한적으로 다시 요청한다.
ALTER TABLE deal ADD COLUMN detail_checked_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE deal ADD COLUMN detail_attempts INTEGER NOT NULL DEFAULT 0;

-- 과거 확인 시각은 남아 있지 않아 마지막으로 값이 바뀐 시각을 하한으로 쓴다.
UPDATE deal SET last_seen_at = updated_at;
-- 상품 URL이 있으면 상세를 이미 확인한 글이다. 나머지는 목록에 남아 있는 동안만 보강 대상이 된다.
UPDATE deal SET detail_checked_at = collected_at WHERE product_url IS NOT NULL;
