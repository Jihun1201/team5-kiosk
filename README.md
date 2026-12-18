# 무인 주문 키오스크 점주용 웹

점주가 로그인해 주문 내역을 확인하고 접수 → 준비중 → 완료 순서로 처리합니다. 5조 설계의 SYS02-001과 SYS02-003 중 주문 관리 부분을 구현했습니다. 고객 주문 입력, 결제와 매출 통계는 범위 밖입니다.

## Windows에서 실행

1. JDK 17 이상을 설치하고 JAVA_HOME 또는 PATH를 설정합니다. 실행 전 ZIP 전체를 쓰기 가능한 폴더에 풉니다.
2. run.bat을 실행합니다. 콘솔에 주소가 나타나면 브라우저에서 http://127.0.0.1:8085 를 엽니다. 포트가 사용 중이면 터미널에서 `run.bat 8090`으로 실행하고 출력된 주소로 접속합니다.
3. 시연용 아이디 `owner`, 비밀번호 `Cafe5!2026`으로 로그인합니다. 공개된 실습 계정이므로 실제 서비스나 외부 네트워크에 배포하지 마세요.
4. 최초 7건 중 107번에서 **준비 시작**을 누르고 **완료 처리**를 누릅니다. 완료 필터와 새로고침으로 결과를 확인합니다. 세션은 로그인 시점부터 30분입니다. 사용 후 로그아웃하고 콘솔에서 Ctrl+C로 종료합니다.
5. 재시작해도 상태가 유지됩니다. 초기화하려면 서버를 종료한 뒤 data 폴더 이름을 다른 이름으로 바꾸고 재실행합니다. 활성 DB 파일은 동시에 두 서버에서 열 수 없습니다.

## 시험 및 문서

- test.bat 또는 `kiosk.bat test`로 JUnit을 실행합니다. 메모리 DB에서 시험하므로 시연 데이터는 바뀌지 않습니다. A01~04 인증, O01~06 주문 처리, I01~04 HTTP 통합 시험입니다.
- `kiosk.bat docs`로 JavaDoc을 생성하고 docs/index.html을 엽니다. 제출 ZIP에는 생성본도 수록했습니다.
- macOS 또는 Linux에서는 루트에서 아래 명령을 실행합니다.

```sh
mkdir -p out
javac --release 17 -encoding UTF-8 -cp 'lib/*' -d out src/kiosk/*.java test/kiosk/*.java
java -jar lib/junit-platform-console-standalone-1.11.4.jar execute --class-path 'out:lib/h2-2.3.232.jar' --scan-class-path --fail-if-no-tests
java -cp 'out:lib/*' kiosk.Server
```

## 구조

- web 폴더에 AdminLoginView와 OrderManageView를 구현했습니다. 자바스크립트에서 화면을 갱신하며 주문 상태 변경 전 서버가 한 번 더 전이 규칙을 검사합니다.
- src/kiosk의 Server가 정적 파일과 HTTP 요청, 세션을 담당합니다. AdminAuthController, OrderController는 업무 규칙을 적용하고 DAO가 JDBC를 통해 H2를 사용합니다.
- db/schema.sql에 테이블 정의와 시연 주문을 두었습니다. 점주 비밀번호는 Database.initialize에서 임의 salt와 PBKDF2-HMAC-SHA256으로 처리합니다.
- GET /api/orders는 목록을 반환합니다. POST /api/login, /api/logout, /api/status는 X-Kiosk 헤더 값 1을 요구합니다. 상태 변경은 id, expected, next를 폼으로 보내며 대상이 없거나 이미 바뀌었으면 409를 반환합니다.
- 실행에는 별도 DB 설치와 인터넷 연결이 필요 없습니다. lib에 H2 2.3.232(MPL 2.0 또는 EPL 1.0)와 JUnit Platform Console Standalone 1.11.4(EPL 2.0 등)를 포함했습니다. 원본은 [H2](https://github.com/h2database/h2database) 및 [JUnit](https://github.com/junit-team/junit5)에서 확인할 수 있습니다. 각 JAR 내부 라이선스와 고지를 따릅니다.

