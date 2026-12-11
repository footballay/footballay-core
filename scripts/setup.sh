#!/usr/bin/env bash
# 새 개발 환경에서 clone 후 한 번 실행한다. 여러 번 실행해도 안전해야 한다.
set -euo pipefail
cd "$(dirname "$0")/.."

git config core.hooksPath .githooks
git config blame.ignoreRevsFile .git-blame-ignore-revs
echo "Git hook, blame 설정 완료"

# TODO: 개발 환경 구축 절차를 이 스크립트에 모은다. 지금은 README의 'Dev Env Setup'을 따라 수동으로 한다.
#   - JDK 17, Docker 설치 확인
#   - docker/dev 컨테이너 실행 (docker/dev/README.md, init-schema.sql, seaweedfs-local.sh 확인)
#   - src/main/resources/application-api.yml 등 커밋되지 않는 비밀 설정 안내 (값은 여기에 적지 않는다)
