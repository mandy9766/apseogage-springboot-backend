# Entities

여러 기능과 화면에서 공유하는 핵심 비즈니스 개념을 둔다.

예: `account`, `scenario`, `simulation-result`, `user`. 각 entity는 필요한 경우에만
`model`, `api`, `ui` 세그먼트를 만들고 외부에는 `index.ts`로 공개한 항목만 노출한다.
