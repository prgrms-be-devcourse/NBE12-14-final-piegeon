#!/usr/bin/env bash
# 부하 테스트용 백엔드 jar를 만든다. 운영 배포(deploy.yml)처럼 backend/build/libs/app.jar로 복사해 두면
# compose.yml이 운영과 같은 Dockerfile로 이미지를 만든다. 테스트는 CI에서 도니 여기서는 건너뛴다.
set -euo pipefail

cd "$(dirname "$0")/../backend"
./gradlew bootJar
cp "$(ls build/libs/*.jar | grep -v -- '-plain.jar' | grep -v '/app.jar$')" build/libs/app.jar
echo "만들었어요: backend/build/libs/app.jar"
