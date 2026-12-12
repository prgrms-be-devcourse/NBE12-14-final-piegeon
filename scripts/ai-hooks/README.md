# AI Harness Hooks (`NBE12-14-final-piegeon`)

AGY(Antigravity), Claude Code, OpenAI Codex CLI가 `backend/AGENTS.md` 및 `backend/.claude/rules/*.md` 규칙을 잘 지키는지 모니터링·검증하는 공용 훅입니다.

## 구성
- `.agents/hooks.json`: AGY 훅 연결
- `.claude/settings.json`: Claude Code 훅 연결
- `.codex/hooks.json`: OpenAI Codex CLI 훅 연결 (최초 1회 Codex 세션에서 `/hooks`로 신뢰 승인 필요)
- `scripts/ai-hooks/audit_log.py` (`PostToolUse`): 모든 도구 실행·규칙 문서 열람·Gradle 실행·코드 규칙 위반 여부를 `.ai-audit.jsonl`에 기록
- `scripts/ai-hooks/guard.py` (`PreToolUse`): 위험/금지 작업 사전 차단
  - `main`/`dev` 브랜치 직접 커밋·푸시 및 `--force` 푸시 차단
  - 시스템 `gradle` 호출 차단 (`./gradlew` 강제)
  - 이미 커밋된 Flyway `V*.sql` 마이그레이션 파일 수정 차단
  - `.env` 직접 수정 차단
  - `rm -rf`, `git reset --hard`, `docker compose down -v` 실행 시 사용자 확인 요청
- `scripts/ai-hooks/verify_stop.py` (`Stop`, 균형형): `backend/` 변경 시 종료 전 자동 검증
  - `LocalDateTime.now()`, Jackson 2 `com.fasterxml.jackson.databind`, 엔티티 `@Setter`/`@Data`, service의 Servlet/SecurityContext, controller `@ResponseStatus`, `global -> domain` import, 신규 주석의 명세 번호(`P-01` 등) 위반 시 종료 차단
  - `./gradlew spotlessCheck` 실패 시 종료 차단
  - `./gradlew build` 세션 내 실행 여부는 `.ai-audit.jsonl`에 모니터링 기록

## 모니터링 리포트 확인
```bash
python3 scripts/ai-hooks/report.py
```

## 일시 비활성화
- AGY: `.agents/hooks.json`의 각 훅 블록에 `"enabled": false` 추가
- 로그 파일 `.ai-audit.jsonl`은 `.gitignore`에 등록되어 있어 Git에 커밋되지 않습니다.
