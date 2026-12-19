# My Travel Diary 3D 9.0.0 사진 분석 검증

[English](#english) · [측정값 CSV](validation/9.0.0/analysis.csv) · [앱 소개](../README.md)

## 사진 분석과 추천 저장에 걸린 시간

| 시험 조건 | 8.0.0 | 9.0.0 |
|---|---:|---:|
| 서로 다른 사진 36장 | 1740 ms | 1656 ms |
| 같은 사진을 0.4초 간격으로 두 장씩 배치한 72장 | 3075 ms | 2047 ms |
| 같은 사진을 40초 간격으로 두 장씩 배치한 72장 | 3030 ms | 3032 ms |

현재 공개판에서 업그레이드할 때의 변화와 성능 비교 기준을 구분했습니다. 9.0.0 직전 GitHub 정식 배포판은 7.0.0이고, 이 시험의 비교 대상은 개발판 8.0.0입니다.

Android 16 x86_64 에뮬레이터에서 두 버전의 분석 코드를 한 프로세스에 넣고 번갈아 실행했습니다. 각 엔진을 한 번씩 예열한 뒤 매번 새 파일로 3회씩 측정한 중앙값입니다. 사진 분석, 세 가지 영상 길이별 추천과 결과 저장을 포함합니다. 아시아·북미 명소 모델은 미리 설치했습니다. 파일 준비와 모델 다운로드 시간은 제외했습니다.

0.4초 간격에서는 동일한 입력 36쌍의 분석 결과를 공유했습니다. 40초 간격에서는 모두 개별 분석했습니다. 실제 연사는 표정, 구도, 위치가 달라질 수 있어 같은 효과를 보장하지 않습니다.

## 선택한 사진과 명소

- 공개 사진 36장에 시험용 좌표와 시각을 부여했습니다. 짧은 영상 15장, 기본 영상 27장, 긴 영상 27장의 사진과 순서가 각 조건에서 두 버전 모두 같았습니다. 각 영상에 시험 방문지 9곳과 직접 지정한 대표 사진이 들어갔습니다.
- 명소 28곳 중 두 버전 모두 15곳의 이름을 맞혔습니다. 자유의 여신상은 리버티섬으로, 미국 국회의사당은 내셔널 몰로 판정했고 11곳은 이름을 제시하지 않았습니다. 나머지 인물·음식 등 8장에서는 명소를 잘못 표시하지 않았습니다.
- 같은 결과가 나온 범위는 이 표본에 한합니다. 개인의 사진 선호도, 실물 휴대폰의 GPU·NPU 처리 속도와 발열은 평가하지 않았습니다.

## 회귀 시험

JVM 검사 491건과 Android 검사 19건을 통과했습니다. 새 여행의 일기 데이터가 추천 완료 전에 준비됐습니다. 별도 시험에서 12장 중 한 장만 수정했을 때 11장의 결과를 재사용했습니다. 분석을 중단한 뒤 일반 캐시에서 완료된 3장을 지워도 복구 기록에서 3장 모두 읽었습니다.

## English

[Measurements (CSV)](validation/9.0.0/analysis.csv) · [Overview](../README.en.md)

| Photos | 8.0.0 | 9.0.0 |
|---|---:|---:|
| 36 different photos | 1740 ms | 1656 ms |
| 72 photos, identical pairs 0.4 s apart | 3075 ms | 2047 ms |
| 72 photos, identical pairs 40 s apart | 3030 ms | 3032 ms |

The preceding public GitHub release was 7.0.0. The comparison uses the 8.0.0 development build. Both analysis engines ran alternately in one Android 16 x86_64 emulator process. Each value is the median of three runs on fresh files after one warm-up per engine. The benchmark includes analysis, photo selection for three film lengths and saving the results. It excludes file setup and downloading the Asia and North America landmark models.

The 0.4-second pairs shared analysis for identical inputs. The 40-second pairs ran independently. The 36 public photos had test coordinates and timestamps. Both versions selected the same photos in the same order for each condition, including the manual cover and all nine test stops. The short, standard and long films contained 15, 27 and 27 photos.

Both versions named 15 of 28 landmarks correctly. Two names referred to the surrounding area and 11 photos received no name. No landmark was assigned to the other eight photos. This sample does not measure personal taste, thermal behavior or device GPU and NPU performance.

All 491 JVM checks and 19 Android checks passed. The diary opened while selection continued. Editing one of 12 photos reused 11 prior results. After interruption and cache eviction the app recovered three completed analyses from the private recovery file.
