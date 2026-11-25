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
