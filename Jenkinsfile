// 배포 파이프라인 (Phase 7).
//
// 역할 분담 — Jenkins 는 빌드 검증을 하지 않는다.
//   컴파일 · 테스트 · 린트 · 계약 검사 : GitLab CI (.gitlab-ci.yml)
//   이미지 빌드 · 배포 · Health · 롤백  : 여기
//
// Jenkins 에서 Gradle/Testcontainers 를 돌리면 통합테스트가 PostgreSQL·Kafka 컨테이너를
// 또 띄워 운영 컨테이너와 메모리를 다툰다. 빌드 검증은 GitLab CI 에 맡긴다.
//
// Webhook 이 아니라 Polling 이다. Jenkins 는 127.0.0.1:8080 에 바인딩돼 있어
// 외부(GitLab)에서 들어올 수 없다. 나가는 방향인 polling 은 제약이 없다.

pipeline {
    agent any

    options {
        // 콜드 빌드가 약 25분이다. 폴링 주기(2분)보다 길어서 빌드가 겹칠 수 있다.
        // 겹치면 같은 compose 프로젝트를 두 빌드가 동시에 건드려 배포가 뒤섞인다.
        //
        // 대기 중 들어온 폴링은 큐에서 하나로 합쳐지므로 빌드가 쌓이지 않는다.
        disableConcurrentBuilds()
        // CI 대기(최대 30분) + 콜드 빌드(25분) 가 겹칠 수 있어 60분으로는 모자란다.
        timeout(time: 90, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '30'))
        timestamps()
    }

    triggers {
        pollSCM('H/2 * * * *')
    }

    environment {
        // 호스트와 같은 경로여야 한다.
        // Jenkins 는 호스트 Docker 데몬에 명령하므로 compose 의 ./infra/... 상대경로가
        // 호스트 기준으로 해석된다. 컨테이너 안 경로가 다르면 빈 디렉터리가 마운트된다.
        DEPLOY_DIR = '/home/ubuntu/apseogage'
        DEPLOY_BRANCH = 'Develop'

        // CI 검증용. Secret 은 여기 없다 — Jenkins Credential 'gitlab-api-token' 을 쓴다.
        GITLAB_URL = 'https://lab.ssafy.com'
        // API 는 프로젝트 경로를 URL 인코딩해서 받는다 ('/' -> %2F). 숫자 ID 대신 쓰면
        // 프로젝트를 옮겨도 이 값만 고치면 된다.
        GITLAB_PROJECT = 's15-fintech-finance-sub1%2FS15P21A308'
        GITLAB_PROJECT_PATH = 's15-fintech-finance-sub1/S15P21A308'

        // CI 완료를 기다리는 상한. 초과하면 배포하지 않는다.
        CI_WAIT_SECONDS = '1800'
        // 파이프라인이 "아직 안 생긴 것" 과 "영영 안 생기는 것" 을 가르는 유예.
        CI_ABSENT_GRACE_SECONDS = '180'
        CI_POLL_SECONDS = '20'

        // CI 검증 스테이지가 바꾼다. 배포 스테이지의 when 이 읽는다.
        SKIP_DEPLOY = 'false'
    }

    stages {
        stage('소스 갱신') {
            steps {
                // Jenkins 자체 workspace 가 아니라 배포 디렉터리를 갱신한다.
                // .env 가 거기 있고, compose 상대경로도 거기 기준이다.
                withCredentials([usernamePassword(
                        credentialsId: 'gitlab-deploy-token',
                        usernameVariable: 'GIT_U',
                        passwordVariable: 'GIT_P')]) {
                    // 자격증명을 URL 이나 .git/config 에 남기지 않는다.
                    // credential.helper 로 그 호출에만 넘긴다.
                    sh '''
                        set -e
                        cd "$DEPLOY_DIR"
                        git checkout -- .
                        git -c credential.helper='!f() { echo "username=$GIT_U"; echo "password=$GIT_P"; }; f' \
                            pull --ff-only origin "$DEPLOY_BRANCH"
                        echo "배포 대상 커밋: $(git rev-parse --short HEAD)"
                    '''
                }
            }
        }

        // GitLab CI 와 Jenkins 는 각자 'Develop 머지' 를 트리거로 삼을 뿐 서로를 모른다.
        // 게이트가 없으면 테스트가 깨진 커밋도 그대로 배포된다.
        //
        // 머지 시점에 막지 않는 이유: 이 팀은 MR 파이프라인 결과를 기다리지 않고 머지한다
        // (CI-가이드 §언제 도는가). 사람을 기다리게 하는 대신 배포를 기다리게 한다 —
        // Jenkins 는 백그라운드로 도는 작업이라 대기 비용을 아무도 부담하지 않는다.
        stage('CI 검증') {
            options {
                // 전체 timeout(90분) 을 CI 대기가 다 먹지 않게 스테이지에 별도 상한을 둔다.
                timeout(time: 35, unit: 'MINUTES')
            }
            steps {
                // Secret 은 withCredentials 로만 넣는다. Jenkins 가 로그에서 마스킹한다.
                // set -x 를 켜지 않고 curl 은 --silent 로 부른다 (cicd SKILL §3).
                withCredentials([string(credentialsId: 'gitlab-api-token', variable: 'GITLAB_TOKEN')]) {
                    script {
                        int rc = sh(returnStatus: true, script: '''
                            set -eu
                            cd "$DEPLOY_DIR"

                            SHA="$(git rev-parse HEAD)"
                            echo "CI 상태를 확인할 커밋: $(git rev-parse --short HEAD)"

                            API="${GITLAB_URL}/api/v4/projects/${GITLAB_PROJECT}/pipelines?sha=${SHA}&per_page=1"
                            NOW="$(date +%s)"
                            WAIT_DEADLINE=$(( NOW + CI_WAIT_SECONDS ))
                            ABSENT_DEADLINE=$(( NOW + CI_ABSENT_GRACE_SECONDS ))

                            while :; do
                                RESPONSE="$(curl --silent --show-error --max-time 15 \\
                                    --write-out '\\n%{http_code}' \\
                                    --header "PRIVATE-TOKEN: ${GITLAB_TOKEN}" \\
                                    "$API")" || {
                                        echo "GitLab API 를 호출하지 못했다 (네트워크/DNS)."
                                        exit 1
                                    }

                                CODE="$(printf '%s' "$RESPONSE" | tail -n1)"
                                BODY="$(printf '%s' "$RESPONSE" | sed '$d')"

                                if [ "$CODE" != "200" ]; then
                                    echo "GitLab API 가 HTTP $CODE 를 반환했다."
                                    echo "  401/403 이면 토큰 문제다. Credential 'gitlab-api-token' 이"
                                    echo "  read_api 스코프를 가진 Access Token(glpat-) 인지 확인한다."
                                    echo "  Deploy Token(gldt-) 은 저장소만 읽을 수 있고 API 는 쓸 수 없다."
                                    exit 1
                                fi

                                # 파이프라인 목록 객체에는 status 키가 하나뿐이고 per_page=1 이라
                                # 첫 매치가 곧 최신 파이프라인의 상태다. (이미지에 jq 가 없다)
                                STATUS="$(printf '%s' "$BODY" | grep -o '"status":"[^"]*"' | head -n1 | cut -d'"' -f4)"

                                case "${STATUS:-none}" in
                                    success)
                                        echo "CI 통과. 배포를 진행한다."
                                        exit 0
                                        ;;
                                    failed)
                                        echo "CI 가 실패했다. 배포하지 않는다."
                                        echo "  ${GITLAB_URL}/${GITLAB_PROJECT_PATH}/-/pipelines?ref=${DEPLOY_BRANCH}"
                                        exit 1
                                        ;;
                                    canceled|skipped)
                                        # 연달아 머지하면 앞 파이프라인이 자동 취소된다 (CI-가이드).
                                        # 실패가 아니라 "더 새 커밋이 온다" 는 뜻이므로 이 빌드만 넘긴다.
                                        echo "CI 가 ${STATUS} 상태다. 더 새로운 커밋이 머지된 것으로 보고 이 빌드는 넘긴다."
                                        exit 2
                                        ;;
                                    none)
                                        # .gitlab-ci.yml 의 잡이 전부 rules:changes 라, 문서만 바뀐 커밋은
                                        # 매칭되는 잡이 없어 파이프라인 자체가 생성되지 않는다.
                                        # 여기서 영구 차단하면 문서 수정이 배포되지 않는다.
                                        if [ "$(date +%s)" -ge "$ABSENT_DEADLINE" ]; then
                                            echo "이 커밋에 대한 파이프라인이 없다."
                                            echo "  변경된 파일이 .gitlab-ci.yml 의 rules:changes 에 걸리지 않은 경우다."
                                            echo "  검증 없이 배포를 진행한다."
                                            exit 3
                                        fi
                                        echo "파이프라인 생성 대기 중..."
                                        ;;
                                    *)
                                        echo "CI ${STATUS} — 완료 대기 중"
                                        ;;
                                esac

                                if [ "$(date +%s)" -ge "$WAIT_DEADLINE" ]; then
                                    echo "CI 가 ${CI_WAIT_SECONDS}초 안에 끝나지 않았다. 배포하지 않는다."
                                    exit 1
                                fi
                                sleep "$CI_POLL_SECONDS"
                            done
                        ''')

                        if (rc == 2) {
                            // 실패가 아니므로 빨간불로 만들지 않는다. 다음 폴링이 최신 커밋을 처리한다.
                            currentBuild.result = 'NOT_BUILT'
                            env.SKIP_DEPLOY = 'true'
                        } else if (rc == 3) {
                            // 배포는 하되 "검증 없이 나갔다" 를 노란불로 남긴다.
                            currentBuild.result = 'UNSTABLE'
                        } else if (rc != 0) {
                            // 조용히 스킵하면 아무도 모른다. 반드시 빨간불로 만든다.
                            error('CI 검증 실패 — 배포를 중단한다.')
                        }
                    }
                }
            }
        }

        stage('배포') {
            when {
                expression { env.SKIP_DEPLOY != 'true' }
            }
            steps {
                // deploy.sh 가 빌드 → up -d → Health 판정 → 실패 시 자동 롤백까지 한다.
                // 실패하면 0 이 아닌 값을 반환하므로 이 스테이지가 빨간불이 된다.
                sh '''
                    set -e
                    cd "$DEPLOY_DIR"
                    bash infra/deploy.sh
                '''
            }
        }
    }

    post {
        success {
            sh '''
                cd "$DEPLOY_DIR"
                echo "===== 배포 성공 ====="
                echo "커밋 : $(git rev-parse --short HEAD)"
                echo "버전 : $(cat /home/ubuntu/.apseogage/CURRENT_VERSION 2>/dev/null || echo unknown)"
                docker compose -f docker-compose.prod.yml ps --format "  {{.Name}}  {{.Status}}"
            '''
        }
        unstable {
            // CI 파이프라인이 없어 검증 없이 배포된 경우다. 배포 자체는 성공했다.
            sh '''
                cd "$DEPLOY_DIR"
                echo "===== 배포 성공 (CI 검증 없음) ====="
                echo "커밋 : $(git rev-parse --short HEAD)"
                echo "버전 : $(cat /home/ubuntu/.apseogage/CURRENT_VERSION 2>/dev/null || echo unknown)"
                echo "이 커밋에는 GitLab 파이프라인이 없었다. 변경 내용이 .gitlab-ci.yml 의"
                echo "rules:changes 에 걸리지 않았는지 확인한다."
                docker compose -f docker-compose.prod.yml ps --format "  {{.Name}}  {{.Status}}"
            '''
        }
        failure {
            // 실패 원인을 한자리에 모은다. deploy.sh 가 롤백했다면 이전 버전이 떠 있다.
            sh '''
                cd "$DEPLOY_DIR"
                echo "===== 배포 실패 ====="
                echo "실패한 버전 : $(cat /home/ubuntu/.apseogage/FAILED_VERSION 2>/dev/null || echo unknown)"
                echo "현재 떠있음  : $(cat /home/ubuntu/.apseogage/CURRENT_VERSION 2>/dev/null || echo unknown)"
                echo "직전 버전    : $(cat /home/ubuntu/.apseogage/PREVIOUS_VERSION 2>/dev/null || echo none)"
                docker compose -f docker-compose.prod.yml ps --format "  {{.Name}}  {{.Status}}" || true
                echo "--- 수동 롤백: bash infra/deploy.sh <이전sha> ---"
                echo "--- 런북: docs/environment/EC2-배포-런북.md §7 ---"
            '''
        }
    }
}
