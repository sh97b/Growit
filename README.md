# Growit (그로잇)

> 쌓인 기록을 읽고, 다음 작은 행동을 찾는 AI 성장 노트

새로운 걸 배우거나 취미를 키울 때, 눈에 띄는 변화가 생길 때까지 꾸준히 이어가도록 돕는 서비스예요.
매일 간단히 기록하면 활동의 흐름이 보이고, AI가 **내 기록을 근거로** 달라진 점을 설명하고 다음 작은 행동을 제안해요.

- 서비스: https://growit-flame.vercel.app/

## 주요 기능

- **기록 직후 AI 카드**: 저장하면 달라진 점, 응원 한마디, 다음에 해 볼 일(5~10분 행동)을 근거 기록과 함께 보여줘요.
- **간편한 기록**: 분야·한 일·연습 시간·막힌 점·나아진 점·감정(직접 만든 감정 포함)을 남기고, 오프라인에서도 저장해 두었다가 올려요.
- **꾸준함 한눈에 보기**: 활동 지도, 주간 통계, 성장 화면(주별 흐름·분야별 기록·자주 쓴 감정)으로 흐름을 보여줘요. 빨강·X 같은 실패 표시나 연속 일수 압박은 없어요.
- **나의 변화·AI 회고**: 과거 기록과 비교해 달라진 점을 근거와 함께 설명하고, 선택한 기간을 돌아봐요. 오래 쉬었다면 복귀용 행동을 줘요.
- **목표 로드맵**: 분야별 단계·항목을 만들어 체크하고, 항목마다 하우투를 붙이고, 기록에서 로드맵 제안도 받아요.
- **도트 그림·도감**: 기록한 날마다 한 칸씩 채워 그림을 완성하고 도감에 모아요.

## 기술 스택

| 구분 | 기술 |
|---|---|
| 프론트엔드 | React, TypeScript, Vite (Vercel, PWA) |
| 백엔드 | Java, Spring Boot, REST API, JWT 인증 |
| 데이터베이스 | MySQL 8 (Flyway 마이그레이션) |
| 인프라 | AWS EC2, Docker Compose, Nginx(HTTPS) |
| AI | 생성형 AI API (서버에서만 호출) |

배포: 프론트는 Vercel, 백엔드는 AWS EC2에서 Docker Compose로 운영하고, DB 백업·복원 스크립트(`scripts/`)를 둬요.

## 아키텍처

```mermaid
flowchart LR
  B[브라우저 / PWA] --> V[Vercel 프론트]
  V -->|HTTPS| N[Nginx]
  N --> S[Spring Boot]
  S --> D[(MySQL)]
  S --> A[AI API]
  subgraph EC2 [AWS EC2 · Docker Compose]
    N
    S
    D
  end
```

## AI 설계 포인트

- 기록에 근거한 문장만 보여줘요. AI 응답의 근거 기록 ID가 그 사용자의 기록인지 서버가 검증해요.
- 응답 형식·문장 규칙 검증에 실패하면 1회 재생성하고, 그래도 실패하면 기록은 저장한 채 AI 문장만 생략해요.
- 실제 AI를 돌려 품질을 점검하는 평가 하네스로 프롬프트를 개선해요.

## 로컬 실행

필요: Java 21, Node.js, MySQL 8.0 (로컬 개발은 Docker 없이 해요)

1. **DB**: 로컬 MySQL에 `growit` 데이터베이스와 계정을 만들어요. 일반 설정은 `.env.example`을 복사해 `.env`로 만들어 채워요.
2. **백엔드**: IntelliJ에서 `backend/`를 열고, 실행 설정의 환경변수에 `DB_PASSWORD`, `JWT_SECRET`(32바이트 이상), `AI_API_KEY`, `AI_MODEL`을 넣은 뒤 `GrowitApplication`을 실행해요. 표는 Flyway가 만들고, AI 키·모델이 비어 있으면 AI 기능만 꺼져요.
3. **프론트엔드**: `cd frontend && npm install && npm run dev`
4. **테스트**: `cd backend && ./gradlew test` (H2 기반이라 비밀 값이 필요 없어요)

비밀 값(`.env`, AI 키 등)은 저장소에 올리지 않아요.

## 만든 사람

반서현 · 인공지능프로젝트 [YD] · 20230898
