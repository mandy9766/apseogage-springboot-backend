# Frontend architecture

이 프로젝트는 Feature-Sliced Design을 프로젝트 규모에 맞게 가볍게 적용한다.

```text
src/
├─ app/       # 진입점, 전역 Provider, 앱 컨트롤러, 전역 스타일
├─ pages/     # URL에 대응하는 화면 조합
├─ features/  # 사용자가 수행하는 비즈니스 기능과 그 상태
├─ entities/  # 여러 기능이 공유하는 핵심 도메인 모델과 표현
└─ shared/    # 비즈니스에 독립적인 API 기반, UI kit, 설정, 유틸리티
```

## Dependency rule

상위 레이어는 하위 레이어만 import한다.

```text
app → pages → features → entities → shared
```

- 같은 레이어의 다른 도메인 slice를 직접 참조하지 않는다.
- slice 밖에서는 해당 slice의 `index.ts` 공개 API만 import한다.
- 서버 상태는 TanStack Query, 화면 간 공유 클라이언트 상태는 Zustand를 사용한다.
- 페이지 한 곳에서만 쓰는 상태와 컴포넌트는 해당 page에 함께 둔다.
- 재사용이 확인되기 전에는 무조건 `shared`로 올리지 않는다.
- `components`, `hooks`, `utils`, `types` 같은 전역 잡동사니 폴더를 만들지 않는다.
- 컴포넌트 스타일은 해당 컴포넌트와 같은 폴더의 CSS Module에 둔다.
- 비어 있는 레이어나 한 파일만 감싸는 이름 반복 폴더는 미리 만들지 않는다.

## v7 prototype compatibility boundary

`prototype-v7` slice는 단일 HTML 프로토타입을 동작 변화 없이 이전하기 위한 호환
경계다. 화면 코드는 `pages/ui`, 원본 목 데이터는
`entities`, 디자인 시스템과 자산 경로 호환 코드는 `shared/ui`와 `shared/lib`에 배치한다.
신규 비즈니스 기능은 이 전역 호환 패턴을 복제하지 않고 위의 일반 의존성 규칙에
따라 구현한다.
