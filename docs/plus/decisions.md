# 잠정 결정 기록 (사용자 부재 중 추천안을 채택한 것)

되돌리는 법은 각 항목 끝에 적는다.

- **D-01 앱 이름·ID.** 앱 이름 `Kelvinscope+`(`app_name` 문자열 한 곳, 6개 언어 파일), applicationId `kr.bbqman.kelvinscope`. 코드 패키지(`com.fluxfilament.thermalcam`)는 그대로 둔다: upstream 병합이 쉽고, 설치 ID와는 무관하다. 되돌리기: strings의 app_name, build.gradle.kts의 applicationId.
- **D-02 재생 소스는 debug 소스셋.** `PlaybackCamera`는 `app/src/debug`에만 있고 MainActivity가 리플렉션으로 찾는다. release APK에는 클래스도 프레임도 없다. 추가로 `FLAG_DEBUGGABLE`을 확인한다. 이유: BuildConfig 없이 release를 깨끗하게 유지. 되돌리기: 해당 디렉터리 삭제 + MainActivity의 `startPlaybackIfAsked`.
- **D-03 버전.** `0.3.0-plus.1`, versionCode 5.
- **D-04 중심 칩과 큰 글꼴.** 라이브 화면 하단 줄(최소·잠금·ε·중심·최대)은 글꼴 배율 200%에서 폭이 모자라 최대값이 잘린다. 배율 1.6 초과면 `중심` 칩을 숨긴다(저장된 켜짐 상태는 유지). 되돌리기: `CENTER_CHIP_MAX_FONT_SCALE`. 같은 화면의 최소/최대 값 높이 잘림(upstream에도 있던 고정 48dp)은 최소 높이로 고쳤다.
- **D-05 측정 영역 6개·모양.** 영역 최대 3→6개(사각형+타원 합산), 기본 배치는 1–3번 사각형, 4–6번 타원. 이름(12자)·모양·영역별 방사율은 영역을 탭하면 뜨는 대화상자에서 바꾸고 SharedPreferences에 저장한다(위치는 upstream처럼 저장 안 함). 영역별 방사율은 최대·평균·최소 읽기에만 쓰고, 비워 두면 전체 방사율을 따른다.
- **D-06 최고·최저 표시 기본 켜짐**(`PREF_EXTREMES` 기본값 true). 이미 설정을 저장한 사용자는 그대로.
- **D-07 중심 측정점.** 번호가 있는 1번 점과 별개인 고정 표식 "C"(카메라의 중앙 4픽셀 평균). 드래그·이름 편집 대상이 아니다. 기본 1번 점도 중앙이라 겹쳐 보일 수 있다.
- **D-08 온도 기록 CSV.** 기존 12개 열은 그대로 두고 뒤에 `center`와 `area1..6_max/mean/min` 19열을 덧붙였다.
- **D-09 한국어.** 번역은 하위 에이전트가 작성했고 원어민 검수 전이다. 진단 화면의 "Log"는 "로그", 온도 기록은 "온도 기록"으로 구분했다.
- **D-10 촬영 후 재분석.** 스냅샷을 열면 파일에 저장된 방사율·반사 온도·상수로 시작하고(upstream은 현재 슬라이더 값을 유지했다), 종료하면 실시간 값을 환경설정까지 포함해 복원한다. 새로 저장하는 PGM 머리말에 `layout_spots/areas/line`, `palette`를 덧붙였다(옛 파일엔 없고 그대로 열린다: 아무것도 추측하지 않음). 열 때 측정점·영역·선·팔레트를 파일대로 놓고 종료하면 실시간 배치로 되돌린다. 되돌리기: `startReview`/`endReview`.
- **D-11 재분석 내보내기.** 리뷰 중 셔터를 누르면 카드·원본 PNG·PGM에 더해 `<이름>.csv`(현재 방사율로 다시 계산한 온도 격자)와 `<이름>-readings.csv`(측정점·중심·영역·선·최고/최저 표)를 `Download/Kelvinscope`에 쓴다. 실시간 촬영에는 추가 파일을 만들지 않는다.
- **D-12 갤러리.** 설정 > 스냅샷 열기는 앱이 저장한 PGM 목록(썸네일, 최신순)을 먼저 보여 주고 "다른 파일…"이 시스템 파일 선택기다. Android 10+에서는 MediaStore가 앱이 만든 파일만 보여 주므로 upstream 앱이나 다른 앱이 만든 파일은 선택기로 연다. PGM은 `Pictures/Kelvinscope/raw`에 저장된다(MIME이 image/…이므로) — 갤러리는 Pictures·Download 둘 다 조회한다.
- **D-13 LAN 뷰어(M4): "네트워크 없음" 원칙의 변경과 보안 설계.** upstream은 네트워크 권한이 전혀 없었다. 이 포크는 설정에서 켤 때만 Wi-Fi 주소에 작은 HTTP 서버를 연다(README 맨 위에 명시). 권한: `INTERNET`, `ACCESS_NETWORK_STATE`, 그리고 targetSdk 37(Android 17)에서 수신 연결에도 요구되는 `ACCESS_LOCAL_NETWORK`(처음 켤 때 "주변 기기" 대화상자; 지시된 두 권한에 이 하나를 더한 것 — 공식 문서 https://developer.android.com/privacy-and-security/local-network-permission). 설계는 opus 하위 에이전트가 검토했고 지적 중 다음을 반영했다: 쓰기 정지 감시(5초)·헤더 전체 3초 마감(느린 연결 방어), 스트림 2개 제한(세 번째는 가장 오래된 것을 교체), 모르는 경로(favicon·touch icon)는 토큰 검사 전에 404로 돌려 실사용자가 스스로 잠기지 않게 함, 토큰을 URL 외에 `HttpOnly; SameSite=Strict` 쿠키로도 받고 페이지가 주소창에서 토큰을 지움, 같은 서브넷만 확인(사설 대역 조건은 제거: 학교·사무실 Wi-Fi는 공인 주소를 줄 수 있고 보호는 토큰이 한다), 반복 파라미터·절대 URL 거부, CSP에 `base-uri/form-action/frame-ancestors`, 스냅샷은 `inline`(아이폰에서 길게 눌러 "사진에 추가"), 10분간 요청이 없으면 자동 종료, Wi-Fi 주소·네트워크 변화 시 종료(이전 세션의 늦은 콜백은 인스턴스 비교로 무시), 회전 중 `onStop`은 종료하지 않음. 일부러 하지 않은 것: IP별 토큰 실패 잠금(128비트 토큰은 대입 불가, IP 맵은 오히려 자원·자기 잠금 위험), 핫스팟 지원(Wi-Fi 클라이언트 주소만 사용 — 지원 안 함이라고 화면에 안내), 개방형(무암호) Wi-Fi 차단(경고 문구만; 평문이라는 점을 화면에 표시). 알려진 한계: TLS 없음(같은 망의 공격자는 영상을 볼 수 있다), 토큰이 담긴 주소는 QR·화면 공유로 노출될 수 있음. 실기기 확인 필요: 아이폰 Safari의 MJPEG·쿠키 동작, Fold8(Android 17)의 권한 대화상자. 되돌리기: 설정 행 삭제 + 매니페스트 권한 3줄 삭제 + `Lan*.kt` 삭제.
