# Flashback 1710 코드 읽기

[English](ARCHITECTURE.md) · **한국어**

**블록 하나를 놓고 녹화를 마친 뒤, 리플레이에서 그 순간으로 돌아가는 과정을 따라가 보겠습니다.** 녹화 파일에는 시작할 때 보이던 월드와 그 뒤에 받은 패킷, 플레이어의 행동 일부가 들어 있습니다. 재생할 때는 별도의 월드를 만들고 그곳에 패킷을 적용합니다. 그래서 같은 장면을 다른 카메라 위치에서 볼 수 있습니다.

[첫 실행](#첫-실행) · [녹화](#녹화) · [파일 열기](#파일-열기) · [재생 한 틱](#재생-한-틱) · [탐색](#탐색) · [역재생](#역재생) · [편집과 렌더링](#편집과-렌더링) · [종료](#종료) · [수정 지점과 테스트](#수정-지점과-테스트)

```mermaid
flowchart TD
    A["녹화 시작"] --> B["SnapshotCapture · 시작 월드"]
    B --> E["ReplayWriter · .fbr"]
    C["MixinNetworkManager · 패킷"] --> D["ReplayRecorder"]
    D --> E
    F["클라이언트 틱 · 체크포인트"] --> D
    E --> G["ReplayReader · 검증과 읽기"]
    G --> H["ReplayPlayer · 재생 제어"]
    H --> I["ReplayPlayback · 시간에 맞춰 패킷 적용"]
    I --> J["ReplaySession · ReplayWorld 관리"]
    J --> K["화면과 소리"]
    L["편집 화면"] --> H
    L --> M["ReplayEditorController · 키프레임 변경"]
    M --> N["ReplayEditorState"]
    N <--> O["ReplayEditStore · .fbr.fbe"]
    N --> H
```

## 첫 실행

저장소 루트에 있는 Gradle Wrapper를 사용하세요. [프로젝트 JDK 설정](../.java-version)은 25이며 [Kotlin 컴파일 대상](../build.gradle.kts)은 JVM 1.8입니다. IntelliJ에서 Gradle JVM을 설정할 때는 게임의 바이트코드 대상 버전과 혼동하지 않도록 주의하세요.

```powershell
.\gradlew.bat test
.\gradlew.bat runClient
```

macOS와 Linux에서는 `./gradlew test`, `./gradlew runClient`를 씁니다. 처음 실행하면 의존성과 게임 개발 환경을 준비하는 시간이 필요합니다. 테스트 보고서는 `build/reports/tests/test/index.html`에서 확인하실 수 있습니다.

1. 월드에 들어가 F9를 누르거나 `/flashback record`를 입력해 녹화를 시작하세요. 시선을 돌리고 선택한 슬롯을 바꾼 뒤 블록을 놓아 보세요.
2. F9를 다시 누르거나 `/flashback stop`을 입력해 녹화를 마치세요. 인스턴스의 `replays/` 아래에 생긴 `.fbr`이 원본입니다.
3. 메인 메뉴의 **리플레이**를 선택하거나 월드에서 `/flashback library`를 입력해 녹화 파일을 여세요. 처음에는 재생이 멈춰 있습니다. 타임라인의 빈 곳을 눌러 블록을 놓기 전후를 비교하세요.
4. **카메라** 트랙에 키프레임을 하나 추가하고 재생을 종료한 뒤 같은 파일을 다시 여세요. 같은 디렉터리의 `.fbr.fbe`에서 키프레임이 복원되는지 확인하세요.

### 소스의 시작점

[Java 소스](../src/main/java/me/yuhan8954/flashback)와 [Kotlin 소스](../src/main/kotlin/me/yuhan8954/flashback)는 같은 패키지 `me.yuhan8954.flashback`을 씁니다. IntelliJ에서 클래스 이름으로 검색하면 두 언어를 한 번에 찾을 수 있습니다. 처음 읽을 때는 아래 세 파일을 순서대로 열어 보세요.

| 파일 | 먼저 볼 곳 | 확인할 내용 |
| --- | --- | --- |
| [Flashback1710.java](../src/main/java/me/yuhan8954/flashback/Flashback1710.java) | `preInit`, `init` | Forge가 호출합니다. 설정을 읽고 이벤트, 명령, 키 바인딩을 등록합니다. |
| [FlashbackRuntime.kt](../src/main/kotlin/me/yuhan8954/flashback/FlashbackRuntime.kt) | `onClientTick` | 각 클라이언트 틱의 시작과 끝에 어떤 코드가 실행되는지 확인하세요. |
| [ReplayPlayer.kt](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPlayer.kt) | `play`, `beginTick`, `tick`, `seek`, `stop` | UI와 명령이 공유하는 재생 제어 경로입니다. 녹화부터 보려면 [ReplayRecorder](../src/main/kotlin/me/yuhan8954/flashback/recording/ReplayRecorder.kt)를 참고하세요. |

**틱**은 게임이 상태를 갱신하는 한 단계입니다. 리플레이에서는 1틱을 50ms로 계산합니다. **패킷**은 서버와 클라이언트가 주고받는 메시지입니다. **Mixin**은 Minecraft 메서드가 실행되는 특정 지점에 모드 코드를 연결합니다. 이벤트 구독만 따라가면 패킷 수집과 렌더링이 보이지 않으므로 [Mixin 등록 목록](../src/main/resources/mixins.flashback1710.json)도 확인하세요.

### 패키지 지도

| 패키지 | 여기서 답을 찾을 질문 |
| --- | --- |
| `command`, `config` | 명령어 인수와 자동 녹화 설정은 어디서 읽을까요? |
| `mixin` (Java) | 게임의 네트워크, 렌더링, 엔티티 변경을 어디서 가로챌까요? |
| `recording` | 언제 녹화를 시작하고 어떤 패킷과 체크포인트를 남길까요? |
| `snapshot` | 월드 상태를 어떻게 복사하고, 차이를 계산하고, 다시 만들까요? |
| `io` | 파일에 어떤 순서로 쓰고 어디까지 읽을 수 있을까요? |
| `replay` | 지금 몇 초이고 어느 패킷까지 적용했으며 어떤 월드를 보여 줄까요? |
| `camera`, `replay/visual` | 시점, 이동 입력, HUD와 표시 시각은 어디서 제어할까요? |
| `editor`, `editor/track` | 선택한 키는 무엇이고 두 키 사이의 값은 얼마일까요? |
| `ui` | 버튼, 패널, 타임라인의 입력과 화면 좌표를 어떻게 처리할까요? |

비슷한 이름이 헷갈리면 **상태가 언제 사라지는지**를 기준으로 살펴보세요. 녹화를 끝내면 `ReplayRecorder`의 파일별 상태가 사라집니다. 탐색으로 월드가 교체되면 그 월드의 변경 기록도 교체되지만 `ReplaySession`과 편집 프로젝트는 유지됩니다. 재생을 끝내면 세션이 닫히고 다음에 열 때는 디스크에 저장한 두 파일에서 다시 시작합니다.

## 녹화

### 시작 시점의 월드

[CommandFlashback](../src/main/kotlin/me/yuhan8954/flashback/command/CommandFlashback.kt), F9 키, [일시 정지 메뉴](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayPauseMenu.kt)에서 보낸 녹화 요청은 모두 `ReplayRecorder`가 처리합니다. [ReplayConfig](../src/main/kotlin/me/yuhan8954/flashback/config/ReplayConfig.kt)에서 자동 녹화를 켜면 접속 이벤트가 시작 요청을 남깁니다. `FlashbackRuntime.startPendingRecording`은 월드와 플레이어가 모두 존재하는 틱까지 기다립니다. 기본 설정에서는 접속 시 자동 녹화가 꺼져 있고 접속 종료 시 자동 저장이 켜져 있습니다.

`startNew`는 [ReplayLibrary](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayLibrary.kt)에서 중복되지 않는 파일명을 얻습니다. `start`는 기존 녹화를 닫고 [SnapshotCapture](../src/main/kotlin/me/yuhan8954/flashback/snapshot/SnapshotCapture.kt)로 월드 시간, 날씨, 플레이어, 로드된 청크, 타일 엔티티와 엔티티를 담습니다. 청크는 월드의 구역이고 타일 엔티티는 상자처럼 블록에 붙은 추가 상태입니다. 이렇게 한 시점의 상태를 묶은 것이 **스냅샷**입니다.

[ReplayWriter](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayWriter.kt)가 최초 스냅샷을 큐에 넣은 다음 녹화 시계를 시작합니다. 전용 스레드가 헤더와 스냅샷을 쓰고 델타 계산과 프레임 인코딩을 담당합니다. 종료 시 큐를 비웁니다. 파일 생성 시각은 밀리초 단위의 절대 시각으로 저장합니다. 패킷과 체크포인트의 시각은 녹화 시작 후 경과한 시간을 나노초 단위로 저장합니다.

### 그 뒤에 바뀌는 것

[MixinNetworkManager](../src/main/java/me/yuhan8954/flashback/mixin/MixinNetworkManager.java)가 수신 패킷과 송신 패킷을 구분합니다.

| 방향 | 녹화할 때 | 재생할 때 |
| --- | --- | --- |
| `CLIENTBOUND` 서버 → 클라이언트 | `processReceivedPackets`와 `channelRead0`의 우선 처리 경로에서 패킷 처리 전후에 `beginDispatch`와 `endDispatch`를 호출합니다. | `ReplaySession.processClientboundPacket`이 재생 전용 핸들러로 전달합니다. |
| `SERVERBOUND` 클라이언트 → 서버 | `recordOutbound`가 이동·회전, 슬롯 변경, 팔 휘두르기, 일부 캐릭터 동작을 담는 네 종류의 패킷만 통과시킵니다. | `ReplayPacketProcessor.applyPlayerAction`이 녹화 속 캐릭터에 직접 반영합니다. |

[ReplayPacketCodec](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCodec.kt)은 패킷 본문을 바이트로 변환합니다. 모드 메시지인 `FMLProxyPacket`은 채널 이름도 필요합니다. 원래 핸들러가 같은 버퍼를 계속 읽으므로 읽기 위치를 옮기지 않고 복사합니다. [RecordedPacket](../src/main/kotlin/me/yuhan8954/flashback/replay/RecordedPacket.kt)은 이 바이트에 클래스명, 방향, 시각, 채널을 붙인 값입니다.

### 중간 저장 지점

긴 녹화를 매번 처음부터 재생하면 탐색이 느려집니다. 그래서 `ReplayRecorder.tick`은 [CheckpointSchedule](../src/main/kotlin/me/yuhan8954/flashback/recording/CheckpointSchedule.kt)에 저장할 때가 됐는지 묻습니다.

- **Delta**는 기본 30초마다 직전 스냅샷에 비해 바뀐 것과 사라진 것을 기록합니다. [SnapshotDelta.create / apply](../src/main/java/me/yuhan8954/flashback/snapshot/SnapshotDelta.java)가 한 쌍입니다.
- **Full**은 기본 300초마다 독립적으로 복원할 수 있는 전체 상태를 씁니다. 두 주기가 겹치면 Full 하나만 씁니다. 각 주기를 0으로 설정하면 해당 종류가 꺼집니다.
- `packetIndex`는 캡처 시점까지 적용한 패킷 개수이며, 복원 후 **다음에 읽을 패킷의 0부터 시작하는 인덱스**이기도 합니다. 네트워크 콜백과 클라이언트 틱이 같은 잠금을 사용하는 이유입니다.

`stop`이 writer를 닫으면 정상 종료 레코드가 붙습니다. 파일 구조와 각 필드 크기는 [FORMAT.md](FORMAT.md)에 있습니다.

## 파일 열기

[ReplayLibraryController](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayLibraryController.kt)는 목록을 만들 때 파일마다 [ReplayReader](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayReader.kt)를 실행합니다. 재생을 선택하면 `ReplayPlayer.play`가 선택한 파일을 다시 읽습니다. 목록 표시부터 느리다면 이 두 단계의 시간을 따로 측정해 보세요.

- v6과 v7은 이전 형식입니다. 현재 형식인 v8에서는 리더가 레코드별 길이와 CRC32를 확인합니다. 정상 종료는 `CLEAN`, 이전 형식은 `LEGACY`입니다.
- 최초 스냅샷까지 읽은 뒤 파일이 끊기면 `TRUNCATED`, 잘못된 레코드를 만나면 `CORRUPT`입니다. 그 앞까지 검증된 내용으로 재생을 시도할 수 있습니다. 헤더나 최초 스냅샷부터 읽지 못하면 목록에 표시하되 재생을 막습니다.
- 길이는 마지막 패킷 시각과 마지막 체크포인트 시각 중 큰 값입니다. 정지 버튼을 누른 시각을 따로 저장하지 않습니다.

`play`는 이전 재생을 정리하고 구간 인덱스와 편집 상태를 준비합니다. [ReplaySession.open](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplaySession.kt)이 기존 월드, 플레이어, 시점, 컨트롤러를 보관한 뒤 새 월드를 연결합니다. [SnapshotRestorer](../src/main/kotlin/me/yuhan8954/flashback/snapshot/SnapshotRestorer.kt)는 월드 기본 상태 → 청크 → 타일 엔티티 → 엔티티 → 플레이어 순으로 복구합니다. 이때 세 객체의 역할을 구분하면 카메라 관련 코드를 읽기 쉽습니다.

| 객체 | 하는 일 |
| --- | --- |
| `session.recordedPlayer` | 녹화 속 캐릭터입니다. 인벤토리와 이동을 재현합니다. |
| `session.player` | 관전자입니다. 평소 `Minecraft.thePlayer`이며 소리를 듣는 위치를 시점에 맞춥니다. |
| `Minecraft.renderViewEntity` | 실제로 화면을 보는 시점입니다. 자유 카메라 또는 녹화된 캐릭터를 가리킵니다. |

바닐라 패킷 핸들러는 `thePlayer`를 직접 읽습니다. 따라서 수신 패킷을 처리하는 동안만 녹화 속 캐릭터로 바꾸고 `finally`에서 관전자를 복구합니다. [ReplayNetworkManager](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayNetworkManager.kt)는 외부 송신을 무시하며 [ReplayNetHandler](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayNetHandler.kt)는 시간 보정과 리스폰 등을 재생에 맞춰 처리합니다.

## 재생 한 틱

`playing`은 세션이 열려 있다는 뜻입니다. **일시 정지 상태에서도 `playing`과 `paused`가 모두 참일 수 있습니다.** 그래야 멈춘 장면에서도 카메라와 편집기를 쓸 수 있습니다.

| 단계 | 실행 순서 |
| --- | --- |
| START | `ReplayPlayer.beginTick` → [ReplayClock.update](../src/main/java/me/yuhan8954/flashback/replay/ReplayClock.java) → In/Out 범위 보정 → [ReplayPlayback.advance](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPlayback.kt) → 월드 시각과 카메라 갱신 → 경계에서 정지 |
| 게임 갱신 | [ReplayWorld](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayWorld.kt)가 누적 재생 시각을 50ms로 나눈 값에서 지난번까지 완료한 틱을 뺍니다. 그 횟수만큼 월드와 엔티티를 갱신합니다. |
| END | 자동 녹화 요청 확인 → `ReplayPlayer.tick`에서 시각 효과, 카메라, 소리와 역재생 프레임 갱신 → 녹화 체크포인트 확인 → HUD와 편집 화면 동기화 |

실효 배속은 수동 배속 × Speed 트랙 값입니다. 예를 들어 수동 2배에 트랙 0.25배면 실제 시간 100ms 동안 녹화 시각은 50ms 진행합니다. 트랙이 비어 있으면 1배, 값이 0이면 재생 시간이 멈춥니다.

정방향에서는 [ReplayPacketCursor.processThrough](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCursor.kt)가 목표 시각 **이하**의 패킷을 파일 순서로 꺼냅니다. [ReplayPacketProcessor](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPacketProcessor.kt)는 개별 패킷을 해석하고 적용한 뒤 되돌리기에 필요한 변경을 기록합니다.

## 탐색

**예를 들어 12초에서 65초로 이동해 보겠습니다.** 30초와 60초에 델타가 있고, 60초의 `packetIndex`가 420이라고 가정하겠습니다.

1. 타임라인의 빈 곳을 클릭하면 `ReplayTimelineWidget.seekToMouse` → `ReplayPlayer.seek` → `ReplayPlayback.seek` 순으로 호출이 이어집니다. 시간은 파일 전체 길이 안으로 제한합니다. In/Out은 다음 `beginTick`에서 적용합니다.
2. [ReplaySegmentIndex](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplaySegment.kt)는 이진 탐색으로 60초 구간을 선택합니다. 캐시에 없으면 시작 스냅샷에 30초, 60초 델타를 차례로 적용합니다. 패킷과 체크포인트는 필요할 때 파일에서 읽습니다.
3. `restoreSegment`가 `session.reset`으로 60초 월드를 새로 만듭니다. 마지막 Full 또는 시작점부터 420번 직전까지의 수신 FML 패킷만 다시 적용해 모드 상태를 보충합니다. 코드에서는 이 작업을 `bootstrap`이라고 부릅니다.
4. 커서를 420으로 맞춥니다. `forward`가 420번부터 65초까지 처리하고 시계와 월드를 65초에 맞춥니다. 65초에 패킷이 없어도 시각은 정확히 65초입니다.
5. 이전 역재생 프레임을 비우고 새 위치에서 한 장을 저장합니다. 카메라와 시간대 효과도 갱신합니다.

이미 62초에 있었다면 같은 구간에서 앞으로 이동하므로 월드를 유지합니다. 68초에서 65초로 직접 탐색하면 뒤로 이동하므로 60초 상태부터 복원합니다. 이 동작은 음수 배속을 선택한 경우와 다릅니다.

## 역재생

패킷에는 대개 변경 **후**의 값만 들어 있습니다. 예를 들어 상자 슬롯 내용이 바뀌었다는 패킷만으로는 이전 아이템을 알 수 없습니다. 이 때문에 최근 30초 동안의 변경 사항과 움직임을 다음 두 가지 방식으로 메모리에 저장합니다.

| 기록 | 보관하는 것 | 복원 방식 |
| --- | --- | --- |
| [ReplayMutationJournal](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayMutationJournal.kt) | 블록, 청크, 인벤토리, 날씨, 엔티티의 이전 상태 등 | [ReplayMutationTimeline](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayMutationTimeline.kt)이 목표보다 늦은 변경부터 역순으로 꺼내 취소합니다. |
| [ReplayReverseHistory](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayReverseHistory.kt) | [프레임](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayReverseFrame.kt)마다 위치, 방향, 속도와 패킷 인덱스 | 앞쪽 프레임까지 되돌려 움직임, 시계 기준, 날씨와 커서를 복원한 뒤 목표 시각까지 진행합니다. |

엔티티를 저장하는 Minecraft 데이터 형식을 NBT라고 합니다. [ReplayMutationState](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayMutationState.kt)는 NBT를 비교할 때 위치, 회전, 속도를 제외합니다. 걷기만 해도 매번 큰 상태를 저장하는 일을 피하고, 움직임은 프레임에 맡깁니다.

[ReplayReversePlanner](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayReverseCoverage.kt)는 두 기록이 **모두** 선택한 프레임을 포함하면 `IN_PLACE`를 선택합니다. 하나라도 부족하면 `REBUILD`를 선택합니다. 예를 들어 80초로 되감는데 이력이 부족하면 50초부터 80초까지 다시 진행하며 프레임을 만듭니다. 다음에 79.95초를 요청할 때도 쓸 수 있습니다. 복원 자체가 새 변경으로 기록되지 않도록 `withoutRecording`은 현재 월드의 저널에 적용합니다.

## 편집과 렌더링

- **입력** — [ReplayTimelineWidget](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayTimelineWidget.kt)이 처음 누른 위치로 키 이동과 탐색을 구분합니다. [ReplayTimelineViewport](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayTimelineViewport.kt)가 픽셀과 나노초 변환, 확대, 이동, 재생 헤드 추적을 맡습니다.
- **변경** — [ReplayEditorController](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayEditorController.kt)가 명령을 받고 [ReplayEditorState](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayEditorState.kt)가 선택과 범위, 마커, 프로젝트를 관리합니다. [ReplayEditProject](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayEditProject.kt)의 다섯 트랙과 마커 행을 구분합니다.
- **평가** — [ReplayTrack](../src/main/java/me/yuhan8954/flashback/editor/track/ReplayTrack.java)은 같은 시각의 키를 교체하고 시각순으로 유지합니다. 두 키 사이의 값은 [트랙 타입](../src/main/kotlin/me/yuhan8954/flashback/editor/track/type)이 계산합니다. 자유 카메라는 [ReplayCameraEvaluator](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayCameraEvaluator.kt)에서 Orbit 값을 우선하고, 없으면 Camera 값을 씁니다.
- **저장** — 편집 명령이 성공하면 [ReplayEditStore](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayEditStore.kt)가 원본 옆의 임시 파일에 트랙, In/Out, 마커를 쓴 뒤 편집본을 교체합니다. v1 카메라 편집도 읽습니다. v2는 트랙마다 ID와 바이트 길이가 있어 모르는 트랙을 건너뛸 수 있습니다. 파일을 옮길 때는 원본과 편집본을 함께 옮겨 주세요.
- **표시** — [ReplayMainPanel](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayMainPanel.kt)이 패널 크기를 정합니다. [MixinEntityRenderer](../src/main/java/me/yuhan8954/flashback/mixin/MixinEntityRenderer.java)는 편집 패널을 먼저 그리고 남은 영역에 월드와 HUD를 그립니다. FOV는 렌더링 때 읽고 Time of Day는 월드의 표시 시각만 덮습니다. 패널과 화면 좌표는 [UI.md](UI.md)에 더 자세히 설명돼 있습니다.

## 종료

`ReplayPlayer.stop`은 시각 효과와 편집 화면을 닫고 `ReplaySession.close`를 호출합니다. 카메라를 닫은 뒤 기존 월드와 플레이어가 있으면 원래 참조와 시점을 되돌리고, 메인 메뉴에서 시작했으면 메뉴로 돌아갑니다. 이후 재생 상태와 시계를 초기화합니다. 탐색 중 `reset`에서는 이 복귀 정보를 덮어쓰지 않습니다.

## 수정 지점과 테스트

[테스트 소스](../src/test/kotlin/me/yuhan8954/flashback)는 기능별로 나뉩니다. 수정할 기능에 따라 아래 표에서 관련 테스트를 찾아보세요. 실제 Mixin 호출 순서, 화면, 모드별 패킷 호환성은 개발 클라이언트에서도 확인하세요.

| 바꾸려는 것 | 먼저 읽을 코드 | 관련 테스트 |
| --- | --- | --- |
| 녹화 주기 | `ReplayConfig`, `CheckpointSchedule` | [CheckpointScheduleTest](../src/test/kotlin/me/yuhan8954/flashback/recording/CheckpointScheduleTest.kt) |
| 새 패킷 지원 | `ReplayRecorder.recordOutbound`, `ReplayPacketCodec`, `ReplayPacketProcessor` | [ReplayPacketCodecTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCodecTest.kt) |
| 파일 형식, 손상 복구 | `ReplayWriter`, `ReplayReader`, `SnapshotReader` | [ReplayFormatV8Test](../src/test/kotlin/me/yuhan8954/flashback/io/ReplayFormatV8Test.kt) |
| 특정 시점에 블록이 사라짐 | `SnapshotDelta`, `ReplaySegmentIndex`, `ReplayPacketCursor` | [SnapshotDeltaTest](../src/test/kotlin/me/yuhan8954/flashback/snapshot/SnapshotDeltaTest.kt), [ReplayCheckpointResolverTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayCheckpointResolverTest.kt), [ReplayPacketCursorTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCursorTest.kt) |
| 배속, 역재생 | `ReplayClock`, `ReplayPlayback.reverseTo`, `ReplayMutationJournal` | [ReplayClockTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayClockTest.kt), [ReplayReverseScenarioTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayReverseScenarioTest.kt), [ReplayMutationStateTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayMutationStateTest.kt) |
| 새 편집 트랙 | `ReplayTrackType`, `ReplayEditProject`, `ReplayEditorTracks`, 컨트롤러, 인스펙터, [번역 파일](../src/main/resources/assets/flashback1710/lang) | [ReplayTrackTest](../src/test/kotlin/me/yuhan8954/flashback/editor/ReplayTrackTest.kt), [ReplayEditStoreTest](../src/test/kotlin/me/yuhan8954/flashback/io/ReplayEditStoreTest.kt) |
| 화면 크기, 확대, 드래그 | `ReplayEditorLayout`, `ReplayTimelineViewport`, `ReplayTimelineHitTest` | [ReplayMainPanelTest](../src/test/kotlin/me/yuhan8954/flashback/ui/ReplayMainPanelTest.kt), [ReplayTimelineViewportTest](../src/test/kotlin/me/yuhan8954/flashback/ui/ReplayTimelineViewportTest.kt) |

한 종류만 실행하려면 `./gradlew test --tests "*ReplayPacketCursorTest"`처럼 이름으로 필터링하세요. 코드 변경 후에는 전체 테스트도 실행하세요.

### 게임에서 확인할 순서

1. 70초 이상 녹화하면서 60초 전후에 서로 다른 블록을 놓으세요. 기본 설정에서는 이 시간 동안 체크포인트가 두 번 생성됩니다.
2. 처음부터 재생한 65초 화면과 12초 → 65초, 68초 → 65초로 이동한 화면을 비교하세요. 블록, 선택 슬롯, 플레이어 위치를 확인하세요.
3. 음수 배속으로 30초 이상 되감은 뒤 정방향으로 바꾸세요. 같은 변화가 두 번 보이거나 빠지지 않는지 확인하세요.
4. 자유 카메라에서 여러 번 탐색해 눈높이를 확인하고 **플레이어** 모드에서도 같은 과정을 반복하세요. 키를 저장하고 다시 열어 편집본을 확인하세요.
5. 메인 메뉴와 월드 안에서 각각 재생을 시작하고 종료해 복귀 위치와 입력을 확인하세요.

모드 고유 상태, 파티클, 소리의 역재생은 완전하지 않습니다. 재현할 때는 원본과 편집본, 모드 구성, 이동 전후의 시각, 일반 재생과 탐색 중 어느 쪽에서 달랐는지를 함께 남기면 원인을 좁히기 쉽습니다. 향후 검증 계획은 [GTNH 통합 계획](GTNH_INTEGRATION_PLAN.md)과 [로드맵](IMPLEMENTATION_ROADMAP.md)을 참고하세요.
