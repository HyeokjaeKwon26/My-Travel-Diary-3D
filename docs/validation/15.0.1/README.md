# My Travel Diary 3D · 15.0.1 검증

[GitHub 릴리스](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/tag/v15.0.1) · [Android 자동 검증](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/actions/runs/52305976437) · [체크섬](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v15.0.1/SHA256SUMS.txt) · [검사 결과](checks.json)

## 15.0.0에서 업데이트

Android 16 x86_64 에뮬레이터에서 기존 정식 앱 15.0.0(120)에 15.0.1(121) 범용 APK를 덮어 설치했다. 최초 설치 시각과 예시 여행 1건의 데이터베이스 행을 비교했다. 방문지 5곳과 이동 구간 4개를 포함한 모든 행이 유지됐고 앱에 보관한 사진 4장의 SHA-256도 같았다.

GitHub 공개 후 15.0.0을 다시 실행해 자동으로 새 버전이 표시되는지 확인했다. 앱이 받은 범용 APK가 릴리스와 일치했고, 앱을 다시 실행해도 설치할 파일이 유지됐다. 이 파일을 ADB로 덮어 설치한 뒤 최초 설치 시각이 유지되고 새 버전 알림이 다시 나오지 않는지 확인했다. 휴대폰에서 설치할 때는 Android의 승인 화면에서 업데이트를 눌러야 한다.

<img src="notification.png" width="260" alt="15.0.0을 열었을 때 나타난 15.0.1 안내"> <img src="ready-to-install.png" width="260" alt="다운로드와 서명 확인 후 설치 버튼">

## 지도와 화면

3D는 가까운 지형 12개만 선택하던 제한을 없애고 화면에 들어오는 지형을 이어 그린다. 그랜드캐니언 경로의 같은 위치에서 찍은 [기존 화면](../../screenshots/15.0.0/playback.png)과 [15.0.1 화면](../../screenshots/15.0.1/playback.png)을 비교할 수 있다.

[별도 지형 실험](../terrain-15/README.md)은 버전 번호를 바꾸기 전 15.0.0과 수정한 렌더러를 디버그 빌드로 교차 측정한 결과다. 24개 지형 타일을 사용한 재생에서 50ms를 넘은 프레임은 144개 중 28개에서 1개로 줄었다. 영상 렌더링에서는 26개에서 0개로 줄었다. 이 수치에 MP4 압축 시간은 포함되지 않는다.

[서재](../../screenshots/15.0.1/home.png) · [일기](../../screenshots/15.0.1/diary.png) · [재생](../../screenshots/15.0.1/playback.png) · [영상 제작](../../screenshots/15.0.1/export.png) · [백업](../../screenshots/15.0.1/backup.png) · [앱 정보](../../screenshots/15.0.1/about.png)

README의 화면 6장은 서명된 15.0.1 앱에서 예시 여행으로 새로 촬영했다. 업데이트 창은 15.0.0에서 촬영했다.

## 빌드 검사

단위 테스트 592개가 통과했고 Android Lint 오류는 없었다. 범용과 ARM64 전용 APK를 각각 검증하고 GitHub에 올린 파일을 다시 받아 원본과 비교했다. 실물 ARM64 기기의 설치와 성능은 확인하지 않았다.
