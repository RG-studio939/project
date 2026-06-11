# 주요 설정값

## Betaflight UART 설정

| 항목 | 설정값 |
|---|---|
| FC 보드 | SpeedyBee F405 V3 |
| 펌웨어 | Betaflight 4.5.2 |
| 통신 방식 | Raspberry Pi → FC MSP_SET_RAW_RC |
| Pi UART 장치 | /dev/serial0 |
| Baudrate | 115200 |
| FC 사용 포트 | UART6 |

## Betaflight Ports 설정

| 포트 | 설정 |
|---|---|
| USB VCP | MSP 활성화 |
| UART6 | Raspberry Pi와 FC 간 MSP 통신용 |
| Serial RX | 비활성화 |
| GPS | 미사용 |
| Telemetry Output | 미사용 |
| Sensor Input | 미사용 |

## MSP RC 채널 매핑

| 채널 | 기능 |
|---|---|
| CH1 | Roll |
| CH2 | Pitch |
| CH3 | Throttle |
| CH4 | Yaw |
| CH5 | AUX1 / ARM |
| CH6 | AUX2 / ANGLE MODE |
| CH7 | 미사용 / 1500 고정 |
| CH8 | 미사용 / 1500 고정 |

## 기본 RC 값

| 항목 | 값 |
|---|---:|
| RC_MIN | 1000 |
| RC_MID | 1500 |
| RC_MAX | 2000 |
| ARM_OFF | 1000 |
| ARM_ON | 1800 |
| ANGLE_ON | 1800 |

## Throttle 설정값

| 항목 | 값 |
|---|---:|
| THROTTLE_STOP | 1000 |
| THROTTLE_IDLE | 1020 |
| THROTTLE_DESCEND_SLOW | 1050 |
| THROTTLE_HOVER_EST | 1150 |
| THROTTLE_CLIMB_SLOW | 1200 |

## Yaw 설정값

| 항목 | 값 |
|---|---:|
| YAW_LEFT_SLOW | 1430 |
| YAW_CENTER | 1500 |
| YAW_RIGHT_SLOW | 1570 |

## Raspberry Pi 네트워크 설정

| 항목 | 설정값 |
|---|---|
| Raspberry Pi AP SSID | MainDrone_AP |
| Raspberry Pi AP IP | 192.168.4.1 |
| MJPEG Stream URL | http://192.168.4.1:8000/stream.mjpg |
| Pad → Pi UDP Port | 5005 |
| Pi → Pad ACK Port | 5006 |

## Android Pad 앱 설정

| 항목 | 설정값 |
|---|---|
| 패키지명 | com.example.dron_test |
| 영상 수신 방식 | MJPEG |
| 객체 추적 방식 | ML Kit Object Detection |
| 제어 명령 송신 방식 | UDP |
| 대상 IP | 192.168.4.1 |
| 대상 Port | 5005 |

## Android Pad 추적 기준값

| 항목 | 값 |
|---|---:|
| CENTER_LEFT_LIMIT | 0.42 |
| CENTER_RIGHT_LIMIT | 0.58 |
| AUTO_COMMAND_INTERVAL_MS | 200 |
| TOO_CLOSE_SCALE | 1.35 |
| TOO_FAR_SCALE | 0.70 |

## 주요 명령 동작

| 명령 | 동작 |
|---|---|
| START | AUX1=1800, THR=1020, 모터 idle 상태 진입 |
| UP_START / UP_HOLD | THR=1200, 천천히 상승 |
| UP_STOP | THR=1150, hover estimate 상태 |
| DOWN_START / DOWN_HOLD | THR=1050, 천천히 하강 |
| DOWN_STOP | THR=1150, hover estimate 상태 |
| TRACK_ON | Pad ML Kit 추적 허용, THR=1150, TRACKING=True |
| YAW_LEFT_HOLD | YAW=1430 |
| YAW_RIGHT_HOLD | YAW=1570 |
| YAW_STOP | YAW=1500 |
| TRACK_OFF | active tracking 중이면 THR=1150, tracking=False 상태에서는 throttle 변경 없음 |
| STOP | 현재 throttle에서 1000까지 단계적으로 감소 후 AUX1=1000, 모터 정지 |

## XIAO ESP32-S3 서브드론 설정

| 항목 | 설정값 |
|---|---|
| 보드 | Seeed Studio XIAO ESP32-S3 |
| 통신 방식 | Wi-Fi UDP |
| Wi-Fi SSID | MainDrone_AP |
| UDP 수신 포트 | 6001 |
| ACK 포트 | 6002 |
| PWM 주파수 | 20000 Hz |
| PWM 해상도 | 8 bit |
| PWM 범위 | 0~255 |
| Failsafe 시간 | 1000 ms |

## XIAO 모터 핀 설정

| 모터 | GPIO |
|---|---:|
| MOTOR_FL_PIN | 1 |
| MOTOR_FR_PIN | 2 |
| MOTOR_RL_PIN | 3 |
| MOTOR_RR_PIN | 4 |

## XIAO PWM 설정값

| 항목 | 값 |
|---|---:|
| PWM_STOP | 0 |
| PWM_IDLE | 45 |
| PWM_HOVER_EST | 95 |
| PWM_CLIMB | 120 |
| PWM_DESCEND | 70 |
| PWM_MAX_SAFE | 180 |

## XIAO 명령 목록

| 명령 | 동작 |
|---|---|
| START / ARM | 모터 idle 상태 진입 |
| STOP / DISARM | 모든 모터 정지 |
| UP / TAKEOFF | 상승용 PWM 출력 |
| UP_STOP / HOVER | hover estimate 출력 |
| DOWN | 하강용 PWM 출력 |
| FORWARD | 전진 |
| BACK / BACKWARD | 후진 |
| LEFT | 좌측 이동 |
| RIGHT | 우측 이동 |
| YAW_LEFT | 좌회전 |
| YAW_RIGHT | 우회전 |
| MOVE_STOP / HOLD | 이동 명령 정지, hover estimate 유지 |
| PWM,FL,FR,RL,RR | 4개 모터 PWM 직접 지정 |