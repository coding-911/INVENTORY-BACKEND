-- API 이름의 "하나"를 "상세"로 바꾼 데 맞춰 권한 설명을 고친다.
UPDATE auth.permissions
SET description = '계정 목록·상세·만들기·수정·삭제, 비밀번호 초기화, 역할 만들기·수정·삭제'
WHERE code = 'USER_MANAGE';
