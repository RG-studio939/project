#include <WiFi.h>
#include <WiFiUdp.h>

const char* WIFI_SSID = "MainDrone_AP";
const char* WIFI_PASSWORD = "12345678";

const int UDP_LISTEN_PORT = 6001;
const int ACK_PORT = 6002;

WiFiUDP udp;

const int MOTOR_FL_PIN = 1;
const int MOTOR_FR_PIN = 2;
const int MOTOR_RL_PIN = 3;
const int MOTOR_RR_PIN = 4;

const int MOTOR_FL_CH = 0;
const int MOTOR_FR_CH = 1;
const int MOTOR_RL_CH = 2;
const int MOTOR_RR_CH = 3;

const int PWM_FREQ = 20000;
const int PWM_RESOLUTION = 8;

const int PWM_STOP = 0;
const int PWM_IDLE = 45;
const int PWM_HOVER_EST = 95;
const int PWM_CLIMB = 120;
const int PWM_DESCEND = 70;
const int PWM_MAX_SAFE = 180;

float trimFL = 1.00;
float trimFR = 1.00;
float trimRL = 1.00;
float trimRR = 1.00;

bool armed = false;
bool flying = false;

int baseThrottle = PWM_STOP;
int rollCmd = 0;
int pitchCmd = 0;
int yawCmd = 0;

String lastCommand = "NONE";
unsigned long lastCommandTime = 0;
unsigned long lastStatusPrintTime = 0;

const unsigned long FAILSAFE_TIMEOUT_MS = 1000;

int clampPwm(int value) {
  if (value < PWM_STOP) return PWM_STOP;
  if (value > PWM_MAX_SAFE) return PWM_MAX_SAFE;
  return value;
}

void writeMotorRaw(int fl, int fr, int rl, int rr) {
  fl = clampPwm((int)(fl * trimFL));
  fr = clampPwm((int)(fr * trimFR));
  rl = clampPwm((int)(rl * trimRL));
  rr = clampPwm((int)(rr * trimRR));

  ledcWrite(MOTOR_FL_CH, fl);
  ledcWrite(MOTOR_FR_CH, fr);
  ledcWrite(MOTOR_RL_CH, rl);
  ledcWrite(MOTOR_RR_CH, rr);
}

void stopMotors() {
  baseThrottle = PWM_STOP;
  rollCmd = 0;
  pitchCmd = 0;
  yawCmd = 0;

  writeMotorRaw(PWM_STOP, PWM_STOP, PWM_STOP, PWM_STOP);
}

void applyMixer() {
  if (!armed) {
    stopMotors();
    return;
  }

  int fl = baseThrottle + pitchCmd + rollCmd - yawCmd;
  int fr = baseThrottle + pitchCmd - rollCmd + yawCmd;
  int rl = baseThrottle - pitchCmd + rollCmd + yawCmd;
  int rr = baseThrottle - pitchCmd - rollCmd - yawCmd;

  writeMotorRaw(fl, fr, rl, rr);
}

void sendAck(IPAddress ip, int port, String command, String result) {
  String msg = "ACK,";
  msg += command;
  msg += ",RESULT=";
  msg += result;
  msg += ",ARMED=";
  msg += armed ? "TRUE" : "FALSE";
  msg += ",FLYING=";
  msg += flying ? "TRUE" : "FALSE";
  msg += ",THR=";
  msg += String(baseThrottle);

  udp.beginPacket(ip, ACK_PORT);
  udp.print(msg);
  udp.endPacket();
}

void printStatus() {
  unsigned long now = millis();

  if (now - lastStatusPrintTime < 1000) {
    return;
  }

  lastStatusPrintTime = now;

  Serial.print("[STATE] armed=");
  Serial.print(armed);
  Serial.print(" flying=");
  Serial.print(flying);
  Serial.print(" baseThrottle=");
  Serial.print(baseThrottle);
  Serial.print(" roll=");
  Serial.print(rollCmd);
  Serial.print(" pitch=");
  Serial.print(pitchCmd);
  Serial.print(" yaw=");
  Serial.print(yawCmd);
  Serial.print(" last=");
  Serial.println(lastCommand);
}

String handleCommand(String cmd) {
  cmd.trim();
  cmd.toUpperCase();

  lastCommand = cmd;
  lastCommandTime = millis();

  if (cmd == "PING") {
    return "PONG";
  }

  if (cmd == "ARM" || cmd == "START") {
    armed = true;
    flying = false;

    baseThrottle = PWM_IDLE;
    rollCmd = 0;
    pitchCmd = 0;
    yawCmd = 0;

    applyMixer();

    Serial.println("[CMD] ARM / START");
    return "ARMED_IDLE";
  }

  if (cmd == "DISARM" || cmd == "STOP") {
    armed = false;
    flying = false;
    stopMotors();

    Serial.println("[CMD] DISARM / STOP");
    return "DISARMED_STOP";
  }

  if (cmd == "TAKEOFF" || cmd == "UP") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    flying = true;
    baseThrottle = PWM_CLIMB;
    rollCmd = 0;
    pitchCmd = 0;
    yawCmd = 0;

    applyMixer();

    Serial.println("[CMD] UP / TAKEOFF");
    return "CLIMB";
  }

  if (cmd == "UP_STOP" || cmd == "HOVER") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    flying = true;
    baseThrottle = PWM_HOVER_EST;
    rollCmd = 0;
    pitchCmd = 0;
    yawCmd = 0;

    applyMixer();

    Serial.println("[CMD] HOVER");
    return "HOVER";
  }

  if (cmd == "DOWN") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    baseThrottle = PWM_DESCEND;
    rollCmd = 0;
    pitchCmd = 0;
    yawCmd = 0;

    applyMixer();

    Serial.println("[CMD] DOWN");
    return "DESCEND";
  }

  if (cmd == "FORWARD") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    baseThrottle = PWM_HOVER_EST;
    pitchCmd = 12;
    rollCmd = 0;
    yawCmd = 0;

    applyMixer();

    Serial.println("[CMD] FORWARD");
    return "FORWARD";
  }

  if (cmd == "BACK" || cmd == "BACKWARD") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    baseThrottle = PWM_HOVER_EST;
    pitchCmd = -12;
    rollCmd = 0;
    yawCmd = 0;

    applyMixer();

    Serial.println("[CMD] BACKWARD");
    return "BACKWARD";
  }

  if (cmd == "LEFT") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    baseThrottle = PWM_HOVER_EST;
    rollCmd = -12;
    pitchCmd = 0;
    yawCmd = 0;

    applyMixer();

    Serial.println("[CMD] LEFT");
    return "LEFT";
  }

  if (cmd == "RIGHT") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    baseThrottle = PWM_HOVER_EST;
    rollCmd = 12;
    pitchCmd = 0;
    yawCmd = 0;

    applyMixer();

    Serial.println("[CMD] RIGHT");
    return "RIGHT";
  }

  if (cmd == "YAW_LEFT") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    baseThrottle = PWM_HOVER_EST;
    rollCmd = 0;
    pitchCmd = 0;
    yawCmd = -10;

    applyMixer();

    Serial.println("[CMD] YAW_LEFT");
    return "YAW_LEFT";
  }

  if (cmd == "YAW_RIGHT") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    baseThrottle = PWM_HOVER_EST;
    rollCmd = 0;
    pitchCmd = 0;
    yawCmd = 10;

    applyMixer();

    Serial.println("[CMD] YAW_RIGHT");
    return "YAW_RIGHT";
  }

  if (cmd == "MOVE_STOP" || cmd == "HOLD") {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    baseThrottle = PWM_HOVER_EST;
    rollCmd = 0;
    pitchCmd = 0;
    yawCmd = 0;

    applyMixer();

    Serial.println("[CMD] MOVE_STOP / HOLD");
    return "HOLD";
  }

  if (cmd.startsWith("PWM,")) {
    if (!armed) {
      return "REJECTED_NOT_ARMED";
    }

    int p1 = cmd.indexOf(',');
    int p2 = cmd.indexOf(',', p1 + 1);
    int p3 = cmd.indexOf(',', p2 + 1);
    int p4 = cmd.indexOf(',', p3 + 1);

    if (p1 < 0 || p2 < 0 || p3 < 0 || p4 < 0) {
      return "PWM_FORMAT_ERROR";
    }

    int fl = cmd.substring(p1 + 1, p2).toInt();
    int fr = cmd.substring(p2 + 1, p3).toInt();
    int rl = cmd.substring(p3 + 1, p4).toInt();
    int rr = cmd.substring(p4 + 1).toInt();

    writeMotorRaw(fl, fr, rl, rr);

    Serial.print("[CMD] PWM RAW ");
    Serial.print(fl);
    Serial.print(",");
    Serial.print(fr);
    Serial.print(",");
    Serial.print(rl);
    Serial.print(",");
    Serial.println(rr);

    return "PWM_RAW_SET";
  }

  Serial.print("[CMD] UNKNOWN ");
  Serial.println(cmd);

  return "UNKNOWN_COMMAND";
}

void checkFailsafe() {
  if (!armed) {
    return;
  }

  unsigned long now = millis();

  if (now - lastCommandTime > FAILSAFE_TIMEOUT_MS) {
    Serial.println("[FAILSAFE] command timeout -> stop motors");

    armed = false;
    flying = false;
    stopMotors();

    lastCommandTime = now;
  }
}

void setup() {
  Serial.begin(115200);
  delay(1000);

  Serial.println();
  Serial.println("====================================");
  Serial.println(" SUB DRONE XIAO ESP32-S3");
  Serial.println(" UDP + Coreless Motor Control");
  Serial.println("====================================");

  ledcSetup(MOTOR_FL_CH, PWM_FREQ, PWM_RESOLUTION);
  ledcSetup(MOTOR_FR_CH, PWM_FREQ, PWM_RESOLUTION);
  ledcSetup(MOTOR_RL_CH, PWM_FREQ, PWM_RESOLUTION);
  ledcSetup(MOTOR_RR_CH, PWM_FREQ, PWM_RESOLUTION);

  ledcAttachPin(MOTOR_FL_PIN, MOTOR_FL_CH);
  ledcAttachPin(MOTOR_FR_PIN, MOTOR_FR_CH);
  ledcAttachPin(MOTOR_RL_PIN, MOTOR_RL_CH);
  ledcAttachPin(MOTOR_RR_PIN, MOTOR_RR_CH);

  stopMotors();

  WiFi.mode(WIFI_STA);
  WiFi.begin(WIFI_SSID, WIFI_PASSWORD);

  Serial.print("[WiFi] Connecting to ");
  Serial.println(WIFI_SSID);

  while (WiFi.status() != WL_CONNECTED) {
    delay(300);
    Serial.print(".");
  }

  Serial.println();
  Serial.print("[WiFi] Connected. IP=");
  Serial.println(WiFi.localIP());

  udp.begin(UDP_LISTEN_PORT);

  Serial.print("[UDP] Listening on port ");
  Serial.println(UDP_LISTEN_PORT);

  lastCommandTime = millis();

  Serial.println("====================================");
}

void loop() {
  int packetSize = udp.parsePacket();

  if (packetSize > 0) {
    char buffer[128];
    int len = udp.read(buffer, sizeof(buffer) - 1);

    if (len > 0) {
      buffer[len] = '\0';
    }

    String cmd = String(buffer);

    IPAddress remoteIp = udp.remoteIP();
    int remotePort = udp.remotePort();

    Serial.print("[RX] ");
    Serial.print(remoteIp);
    Serial.print(":");
    Serial.print(remotePort);
    Serial.print(" -> ");
    Serial.println(cmd);

    String result = handleCommand(cmd);

    sendAck(remoteIp, remotePort, cmd, result);
  }

  checkFailsafe();
  printStatus();

  delay(5);
}