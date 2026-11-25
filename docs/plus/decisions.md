# 잠정 결정 기록 (사용자 부재 중 추천안을 채택한 것)

되돌리는 법은 각 항목 끝에 적는다.

- **D-01 앱 이름·ID.** 앱 이름 `Kelvinscope+`(`app_name` 문자열 한 곳, 6개 언어 파일), applicationId `kr.bbqman.kelvinscope`. 코드 패키지(`com.fluxfilament.thermalcam`)는 그대로 둔다: upstream 병합이 쉽고, 설치 ID와는 무관하다. 되돌리기: strings의 app_name, build.gradle.kts의 applicationId.
- **D-02 재생 소스는 debug 소스셋.** `PlaybackCamera`는 `app/src/debug`에만 있고 MainActivity가 리플렉션으로 찾는다. release APK에는 클래스도 프레임도 없다. 추가로 `FLAG_DEBUGGABLE`을 확인한다. 이유: BuildConfig 없이 release를 깨끗하게 유지. 되돌리기: 해당 디렉터리 삭제 + MainActivity의 `startPlaybackIfAsked`.
- **D-03 버전.** `0.3.0-plus.1`, versionCode 5.
