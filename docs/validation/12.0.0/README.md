# My Travel Diary 3D 12.0.0 검증

## 빌드 97 지도 및 설치 검증

- JVM 테스트 550건과 지도·영상 관련 Android 테스트 10건을 통과했습니다. 빌드 96 위에 설치한 후 예시 여행의 제목과 835.5km, 사진 4개, 2일 일정, 사진책 첫 페이지가 유지됐습니다.
- Android 16 x86_64 에뮬레이터에서 빌드 96과 97을 교차 실행했습니다. 디버그 빌드마다 480×320 화면에서 1·4·8배속을 두 번씩, 매회 36프레임씩 측정했습니다. 픽셀을 읽는 시간도 포함합니다.
- 프레임 시간 중앙값은 11.42ms에서 10.26ms로, 95백분위는 49.91ms에서 47.50ms로 바뀌었습니다. 3D는 소프트웨어 GPU를 사용했고, 빌드 97의 가장 긴 프레임은 1.12초였습니다. 실제 휴대폰 성능과 다를 수 있습니다.
- [기본 지도](../../screenshots/12.0.0/playback.png) · [여행 일기](../../screenshots/12.0.0/diary.png) · [빌드 96의 사진 분석 및 지도 검증](analysis-96.md)

## 빌드 95의 검증 기록

기준은 11.0.0이고 두 버전 모두 Android 16 x86_64 가상 기기에서 실행했습니다. [측정 원자료](results.json)의 시간 단위는 ms입니다.

- JVM 테스트 533건과 Android 테스트 53건을 통과했습니다. 반복 실행한 항목은 한 번만 셌습니다.
- 서명된 APK를 기존 설치 위에 적용한 후 최초 설치 시각과 예시 여행의 제목, 835.5km, 미디어 4개, 2일 일정과 사진책을 확인했습니다. 반대 에디션의 11.0.0 ZIP도 별도로 복원했습니다.
- 10가지 실행 순서로 1,000번 시험했습니다. 사진 추가 중 제목·대표 사진·위치 변경, 여행 삭제·교체, 취소·손상, 같은 파일 재시도를 포함합니다.
- 1,000장에 30장을 더한 시험에서는 사진 테이블의 행 삽입과 삭제가 30,465건과 30,435건에서 30건과 0건으로 줄었습니다. 시간은 트리거를 끄고 35,622,029바이트의 JPEG 30장으로 준비 실행 후 8회씩 측정했습니다. 이전 버전은 3코어, 새 버전은 4코어 설정이어서 환경 차이도 포함됩니다.
- 명소 28장과 대조 사진 8장을 두 장씩 사용했습니다. 아시아·북미 모델을 설치한 상태에서 같은 기기로 두 버전을 교차 실행했습니다. 버전마다 두 번 설치하고 매번 6개 여행을 새로 분석했습니다. 선호도와 일반적인 명소 인식률을 추정하기에는 표본이 작습니다.
- 720p 30fps MP4 전체를 디코딩했습니다. 지도 섬광은 주행 구간에서 48개 구역 중 4개 이상이 급변했다 바로 돌아오는 프레임의 수입니다. 실시간 재생 FPS는 측정하지 않았습니다.
- 분할 백업은 32MiB 경계를 실제 파일로 넘겼습니다. 수십 GiB 파일과 상용 클라우드 제공자는 별도 실증이 필요합니다.

## 다시 검증하기

JDK 17과 Android SDK를 설정하고 저장소 루트에서 실행합니다.

~~~powershell
.\gradlew.bat testDebugUnitTest assembleDebug assembleDebugAndroidTest
python tools/verify_engine.py ../Traveler
python tools/check_shared_engine.py ../Traveler
~~~

다음 명령은 디버그 APK와 테스트 APK를 설치한 전용 Android 에뮬레이터에서 실행합니다. 테스트가 가상 여행을 생성·삭제하므로 실제 여행을 보관하는 기기는 분리해 두세요.

~~~powershell
adb -e shell am instrument -w -e class com.traveler.core.media.MediaIncrementalAndroidTest -e storageBenchmark 8 com.traveler.threed.next.test/androidx.test.runner.AndroidJUnitRunner
adb -e shell am instrument -w -e class com.traveler.core.media.MediaCommitStressAndroidTest -e storageStress 1000 com.traveler.threed.next.test/androidx.test.runner.AndroidJUnitRunner
adb -e shell am instrument -w -e class com.traveler.feature.atlas.JourneyReviewAndroidTest com.traveler.threed.next.test/androidx.test.runner.AndroidJUnitRunner
~~~
