#!/usr/bin/env bash
# 운영 서버에서 실행하는 배포 스크립트. 보통은 GitHub Actions(.github/workflows/deploy.yml)가 SSH로 부릅니다.
#   bash deploy/deploy.sh <이미지 태그(커밋 SHA)> <GHCR 사용자>   (GHCR 토큰은 표준 입력으로)
# 하는 일: .env의 IMAGE_TAG 기록 → GHCR 로그인 → 이미지 pull → 다시 띄우고 healthy 확인 → nginx 설정 다시 읽기 → 로그아웃 → 우리 옛 이미지 정리
set -euo pipefail

tag="${1:?이미지 태그(커밋 SHA)를 넘겨 주세요}"
actor="${2:?GHCR 사용자 이름을 넘겨 주세요}"
image_prefix="ghcr.io/pickong/pickong"

cd "$(dirname "$0")/.."
compose() { docker compose -f compose.prod.yml "$@"; }

[ -f .env ] || { echo "저장소 루트에 .env(DB_PASSWORD)가 없습니다. .env.prod.example 참고" >&2; exit 1; }
[ -f backend/.env ] || { echo "backend/.env가 없습니다. backend/.env.example 참고" >&2; exit 1; }

# 지금 돌고 있는 버전을 .env에 남겨 손으로 하는 docker compose 명령(ps · logs · restart)도 같은 이미지를 쓰게 합니다.
# sed -i는 파일 권한(600)을 그대로 둡니다.
if grep -q '^IMAGE_TAG=' .env; then
  sed -i "s/^IMAGE_TAG=.*/IMAGE_TAG=${tag}/" .env
else
  [ -z "$(tail -c1 .env)" ] || echo >> .env
  echo "IMAGE_TAG=${tag}" >> .env
fi

docker login ghcr.io -u "$actor" --password-stdin >/dev/null
trap 'docker logout ghcr.io >/dev/null 2>&1 || true' EXIT

compose pull frontend backend
# backend가 healthy가 될 때까지 기다리고, 실패하면 배포를 실패로 끝냅니다(Flyway 마이그레이션도 이때 적용).
compose up -d --remove-orphans --wait --wait-timeout 300

# proxy는 이미지 · compose 설정이 같으면 다시 만들어지지 않으므로, 바뀐 deploy/nginx/를 직접 다시 읽게 합니다.
# 설정이 틀리면 여기서 실패하고, 돌고 있는 nginx는 예전 설정을 그대로 씁니다.
compose exec -T proxy nginx -t
compose exec -T proxy nginx -s reload

# 공용 서버라 docker image prune(전체 정리)은 쓰지 않습니다. 우리 이미지 중 이번 버전이 아닌 것만 지웁니다.
docker image ls --filter "reference=${image_prefix}-*" --format '{{.Repository}}:{{.Tag}}' \
  | grep -v -e ":${tag}\$" | xargs -r docker rmi >/dev/null 2>&1 || true

echo "배포 완료: ${tag}"
