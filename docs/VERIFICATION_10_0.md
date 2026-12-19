# My Travel Diary 3D 10.0.0 사진 분석 검증

[English](#english) · [실행별 측정값](validation/10.0.0/analysis.csv) · [사진별 결과](validation/10.0.0/selection.csv) · [모델 추가 시험](validation/10.0.0/models.csv)

## 처음 가져온 사진을 분석하고 추천을 저장하기까지

| 사진 수 | 9.0.0 | 10.0.0 | 시간 변화 |
|---:|---:|---:|---:|
| 36 | 1690.5 ms | 1648 ms | -2.5% |
| 72 | 1919.5 ms | 1871 ms | -2.5% |

Android 16 x86_64 에뮬레이터에서 두 분석 엔진을 한 디버그 프로세스 안에서 번갈아 실행했습니다. 아시아·북미 모델을 미리 설치하고 엔진별 첫 1회를 제외한 8회의 중앙값을 냈습니다. 매번 새 파일로 여행을 만들어 이전 사진 분석을 재사용한 수가 0인지 확인했습니다. 파일 복사, 모델 다운로드, 화면을 여는 시간은 제외했습니다. 72장은 같은 사진을 0.4초 간격으로 두 번씩 넣어 만든 36쌍으로, 서로 다른 사진은 36장입니다.

매회 앱 프로세스까지 다시 시작한 36장 시험은 버전별 16회 중앙값이 9.0.0에서 2607 ms, 10.0.0에서 2624 ms였습니다. 이 조건에는 모델 초기화가 포함됩니다. 같은 조건의 프로세스 CPU 시간 중앙값은 4234.5 ms에서 4127.5 ms로 변했습니다. 2D와 3D는 측정 시점이 달라 두 앱의 절대 시간은 비교할 수 없습니다.

### 실행 순서와 변동 폭

[집계 코드](validation/10.0.0/summary.py)를 내려받아 analysis.csv와 같은 폴더에서 `python summary.py`를 실행하면 중앙값과 구간을 다시 계산할 수 있습니다.

가까운 시점의 두 실행을 한 쌍으로 묶어 9.0.0 대비 시간 변화율을 계산했습니다. 아래 수치는 쌍별 변화율의 중앙값이므로 위 표의 버전별 중앙값을 나눈 값과 다를 수 있습니다. 구간은 같은 쌍 수로 복원 추출한 중앙값 10,000개에서 2.5%와 97.5% 지점을 골랐습니다. 범위에 0이 들어가면 일관된 속도 차이를 확인하기 어렵습니다.

| 사진 수 | 쌍별 중앙값 | 95% 부트스트랩 구간 |
|---:|---:|---:|
| 36 | -5.6% | -10.6% … -0.1% |
| 72 | -0.6% | -9.1% … +5.7% |
| 36 (fresh process) | -4.5% | -11.6% … +11.0% |

서명 빌드는 위의 새 여행 비교를 끝낸 뒤에 진행했습니다. 별도 프로세스 시험 중 다른 에뮬레이터에서 화면을 촬영한 구간이 있습니다. 오래 걸린 실행도 포함했습니다. [측정값](validation/10.0.0/analysis.csv)의 warmup 열이 1인 행만 중앙값에서 제외했습니다.

[시험 코드](../app/src/androidTest/java/com/traveler/core/media/PhotoQualityAndroidTest.kt)를 바탕으로 9.0.0의 분석기와 명소 분류기, 기존 JPEG 처리 경로를 시험용으로 연결하고 같은 저장·선정 환경에서 비교했습니다. 9.0.0 단독 실행 기록과도 사진 특징과 선정 순서를 대조했습니다. 이 시간은 두 APK 전체의 기동 속도나 실기기 성능을 뜻하지 않습니다. 에뮬레이터 부하에 따라 측정값이 흔들리므로 작은 차이는 보수적으로 해석해야 합니다.

## 처음에 더 걸린 시간은 어디에서 나왔나

[최적화 전 2D 진단](validation/10.0.0/profile-2d.csv)에서 첫 실행을 제외한 4회 중앙값을 비교했습니다. 2D 개발판은 9.0.0보다 36장 시험에서 15.5 ms, 72장 시험에서 65 ms 더 걸렸습니다. 촬영 위치와 지명 자료의 대조에 각각 약 34 ms와 35 ms가 들었습니다. 사진을 읽으면서 재사용 여부를 확인하는 단계도 각각 57 ms와 52 ms 길어졌습니다. 여러 단계가 동시에 실행되므로 이 수치를 합산할 수 없습니다.

두 앱 모두 사진에 맞는 유형의 지명이 있을 때만 주변 자료를 읽도록 바꿨습니다. 짧은 여행이나 연사에서는 장면 분석을 기다리는 동안 얼굴과 명소를 검사합니다. JPEG를 읽을 때 방향 정보를 함께 처리하고, 명소 모델에 넘길 RGB 버퍼는 다음 사진에도 씁니다. 일반 기기에서는 연속으로 다른 여행을 분석할 때 CPU 모델을 최대 두 개까지 잠시 보관합니다.

## 명소와 사진 선정

- 공개 사진에 시험용 좌표와 촬영 시각을 지정했습니다. 명소 28곳 중 9.0.0은 15곳 정답, 다른 지명 2곳, 보류 11곳이었습니다. 10.0.0은 19곳 정답, 다른 지명 0곳, 보류 9곳이었습니다. 인물과 기타 사진 8장에는 두 버전 모두 명소 이름을 붙이지 않았습니다.
- 추가 4곳은 자유의 여신상, 후지산, 도쿄 타워, 도쿄 스카이트리입니다. 사진 특징과 가까운 지명을 함께 쓴 **위치 기반 추정**입니다. 실제 촬영 지점이 멀거나 GPS가 부정확하면 결과가 달라집니다.
- 짧은 영상 15장, 기본·긴 영상 각각 27장에 직접 지정한 대표 사진과 9개 방문지가 모두 포함됐습니다. 중복은 없었습니다. 기존과 같은 사진은 각각 14장, 24장, 24장이었습니다. 앱 내부 기술 점수 평균은 짧은 영상에서 407.00 → 406.67, 기본·긴 영상에서 406.48 → 406.78입니다. 사람이 평가한 선호도는 측정하지 않았습니다.

## 명소 모델을 나중에 받으면

[모델 추가 시험](../app/src/androidTest/java/com/traveler/core/media/AddedModelTest.kt)에서 36장의 얼굴·장면 정보를 유지하고 명소만 확인했습니다. 10.0.0에서 모델을 추가한 뒤 1.710초, 임시 캐시 제거 후 같은 모델로 다시 실행할 때 0.340초가 걸렸습니다. 첫 1회를 제외한 3회 중앙값입니다. 36장 모두 저장된 결과를 복구했고 추천 순서도 유지했습니다.

단위 테스트 499개와 분석·지도·영상·백업 등 Android 회귀 테스트 37개를 통과했습니다. 2D와 3D 사이의 사진 포함 백업 복원도 검사했습니다.

## English

[Recompute the timing summary](validation/10.0.0/summary.py) with Python 3.10 or newer and [analysis.csv](validation/10.0.0/analysis.csv) in the same folder.

The table gives median analysis and recommendation-save times for 36 distinct photos and 72 files containing 36 identical pairs 400 ms apart. Each engine ran once for warm-up and eight times with new files, alternating in one Android 16 x86_64 debug process. The test used the 9.0.0 analyzer, classifier and JPEG path with shared storage and selection code. We checked its outputs against standalone 9.0.0 results. The Asian and North American models were preinstalled. File staging, model downloads and opening the UI were excluded. Host load varied. Small differences may fall within that variation.

In a separate 36-photo test with a fresh app process for each run, the medians across 16 runs per version were 2607 ms for 9.0.0 and 2624 ms for 10.0.0. This includes model initialization. The process CPU medians were 4234.5 ms and 4127.5 ms. The second table shows median changes within adjacent pairs and percentile intervals from 10,000 paired bootstrap samples. The fresh-process runs overlapped with other emulator work. All slow runs are included. An interval spanning zero provides no clear evidence of a consistent change.

Correct landmark names rose from 15 to 19 out of 28. Four additional names used both scene labels and assigned test coordinates. Neither version named landmarks in the eight controls. All three cuts retained the manual choice and covered all nine stops without duplicates. This test did not measure viewer preference. After adding models the app reused face and scene results. After clearing the temporary cache it restored all 36 results with unchanged selections. The suite passed 499 unit tests and 37 Android regression tests, including cross-edition restore.
