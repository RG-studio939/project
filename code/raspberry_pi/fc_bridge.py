import socket
import struct
import time
import threading
import json
import os
import serial

UDP_LISTEN_IP = "0.0.0.0"
UDP_LISTEN_PORT = 5005
ACK_PORT = 5006

ROI_FILE = "/home/corn/vision_roi.json"

FC_PORT = "/dev/serial0"
FC_BAUD = 115200

MSP_SET_RAW_RC = 200

RC_MIN = 1000
RC_MID = 1500
RC_MAX = 2000

THROTTLE_STOP = 1000
THROTTLE_IDLE = 1020

THROTTLE_HOVER_EST = 1150
THROTTLE_CLIMB_SLOW = 1200
THROTTLE_DESCEND_SLOW = 1050

YAW_LEFT_SLOW = 1430
YAW_RIGHT_SLOW = 1570

ARM_OFF = 1000
ARM_ON = 1800

ANGLE_ON = 1800

RC_SEND_HZ = 50
RC_SEND_INTERVAL = 1.0 / RC_SEND_HZ

state_lock = threading.Lock()

state = {
    "started": False,
    "armed": False,
    "tracking": False,
    "target_selected": False,
    "landing": False,
    "last_command": "NONE",
    "last_client_ip": "NONE",
    "count": 0,
    "roll": RC_MID,
    "pitch": RC_MID,
    "throttle": THROTTLE_STOP,
    "yaw": RC_MID,
    "aux_arm": ARM_OFF,
    "aux_angle": ANGLE_ON,
    "mode": "BOOT",
    "last_roi": None
}

ser = None
slow_landing_thread = None


def clamp(value, low, high):
    return max(low, min(high, int(value)))


def set_rc(
    roll=None,
    pitch=None,
    throttle=None,
    yaw=None,
    aux_arm=None,
    aux_angle=None,
    mode=None
):
    with state_lock:
        if roll is not None:
            state["roll"] = clamp(roll, RC_MIN, RC_MAX)
        if pitch is not None:
            state["pitch"] = clamp(pitch, RC_MIN, RC_MAX)
        if throttle is not None:
            state["throttle"] = clamp(throttle, RC_MIN, RC_MAX)
        if yaw is not None:
            state["yaw"] = clamp(yaw, RC_MIN, RC_MAX)
        if aux_arm is not None:
            state["aux_arm"] = clamp(aux_arm, RC_MIN, RC_MAX)
        if aux_angle is not None:
            state["aux_angle"] = clamp(aux_angle, RC_MIN, RC_MAX)
        if mode is not None:
            state["mode"] = mode


def make_ack(command, result):
    with state_lock:
        return (
            f"ACK,{command},"
            f"RESULT={result},"
            f"STARTED={state['started']},"
            f"ARMED={state['armed']},"
            f"TRACKING={state['tracking']},"
            f"LANDING={state['landing']},"
            f"MODE={state['mode']},"
            f"ROLL={state['roll']},"
            f"PITCH={state['pitch']},"
            f"THR={state['throttle']},"
            f"YAW={state['yaw']},"
            f"AUX1={state['aux_arm']},"
            f"AUX2={state['aux_angle']},"
            f"COUNT={state['count']},"
            f"TIME={time.time():.2f}"
        )


def save_roi_to_file(roi):
    try:
        with open(ROI_FILE, "w", encoding="utf-8") as f:
            json.dump(roi, f, ensure_ascii=False, indent=2)

        print(f"[ROI FILE] saved to {ROI_FILE}", flush=True)

    except Exception as e:
        print(f"[ROI FILE ERROR] {e}", flush=True)


def clear_roi_file():
    try:
        if os.path.exists(ROI_FILE):
            os.remove(ROI_FILE)

        with state_lock:
            state["target_selected"] = False
            state["last_roi"] = None

        print("[CMD] CLEAR_ROI -> ROI file removed", flush=True)
        return "ROI_CLEARED"

    except Exception as e:
        print(f"[CMD] CLEAR_ROI ERROR -> {e}", flush=True)
        return "ROI_CLEAR_ERROR"


def msp_checksum(data: bytes) -> int:
    c = 0

    for b in data:
        c ^= b

    return c


def msp_send(command: int, payload: bytes = b""):
    global ser

    if ser is None:
        return False

    size = len(payload)
    body = bytes([size, command]) + payload
    cs = msp_checksum(body)
    packet = b"$M<" + body + bytes([cs])

    try:
        ser.write(packet)
        return True

    except Exception as e:
        print(f"[MSP ERROR] write failed: {e}", flush=True)
        return False


def send_rc_to_fc():
    with state_lock:
        channels = [
            state["roll"],
            state["pitch"],
            state["throttle"],
            state["yaw"],
            state["aux_arm"],
            state["aux_angle"],
            RC_MID,
            RC_MID
        ]

    payload = struct.pack("<8H", *channels)
    return msp_send(MSP_SET_RAW_RC, payload)


def fc_loop():
    print("[FC] MSP RC sender loop started", flush=True)

    while True:
        send_rc_to_fc()
        time.sleep(RC_SEND_INTERVAL)


def init_fc():
    global ser

    try:
        ser = serial.Serial(
            FC_PORT,
            FC_BAUD,
            timeout=0.01,
            write_timeout=0.01
        )

        print(f"[FC] Opened {FC_PORT} at {FC_BAUD}", flush=True)
        return True

    except Exception as e:
        print(f"[FC ERROR] Could not open {FC_PORT}: {e}", flush=True)
        print("[FC ERROR] MSP RC output will not work.", flush=True)
        return False


def action_start():
    with state_lock:
        state["started"] = True
        state["armed"] = True
        state["tracking"] = False
        state["landing"] = False

    set_rc(
        roll=RC_MID,
        pitch=RC_MID,
        yaw=RC_MID,
        throttle=THROTTLE_IDLE,
        aux_arm=ARM_ON,
        aux_angle=ANGLE_ON,
        mode="START_ARM_IDLE"
    )

    print("[CMD] START -> ARM ON, throttle idle", flush=True)
    return "START_ARM_IDLE"


def slow_land_and_disarm():
    with state_lock:
        state["landing"] = True
        state["tracking"] = False
        start_throttle = state["throttle"]

    start_throttle = clamp(start_throttle, THROTTLE_STOP, RC_MAX)

    print(f"[LAND] slow landing from current throttle={start_throttle}", flush=True)

    set_rc(
        roll=RC_MID,
        pitch=RC_MID,
        yaw=RC_MID,
        throttle=start_throttle,
        mode="LANDING_START_FROM_CURRENT"
    )

    time.sleep(0.2)

    print("[LAND] smooth throttle down", flush=True)

    for thr in range(start_throttle, THROTTLE_STOP - 1, -3):
        set_rc(
            roll=RC_MID,
            pitch=RC_MID,
            yaw=RC_MID,
            throttle=thr,
            mode="LANDING_SMOOTH_DOWN"
        )
        time.sleep(0.04)

    set_rc(
        roll=RC_MID,
        pitch=RC_MID,
        yaw=RC_MID,
        throttle=THROTTLE_STOP,
        aux_arm=ARM_OFF,
        aux_angle=ANGLE_ON,
        mode="DISARMED"
    )

    with state_lock:
        state["started"] = False
        state["armed"] = False
        state["tracking"] = False
        state["landing"] = False

    print("[LAND] disarmed, motor stop", flush=True)


def action_stop():
    global slow_landing_thread

    with state_lock:
        if state["landing"]:
            return "ALREADY_LANDING"

        state["tracking"] = False

    slow_landing_thread = threading.Thread(
        target=slow_land_and_disarm,
        daemon=True
    )
    slow_landing_thread.start()

    print("[CMD] STOP -> smooth landing thread started", flush=True)
    return "STOP_SMOOTH_LAND_STARTED"


def handle_roi(command):
    parts = command.split(",")

    if len(parts) != 7:
        return "ROI_FORMAT_ERROR"

    try:
        left = int(parts[1])
        top = int(parts[2])
        right = int(parts[3])
        bottom = int(parts[4])
        view_width = int(parts[5])
        view_height = int(parts[6])

    except ValueError:
        return "ROI_PARSE_ERROR"

    roi = {
        "left": left,
        "top": top,
        "right": right,
        "bottom": bottom,
        "view_width": view_width,
        "view_height": view_height,
        "timestamp": time.time()
    }

    with state_lock:
        state["target_selected"] = True
        state["last_roi"] = roi

    save_roi_to_file(roi)

    print(
        f"[CMD] ROI -> left={left}, top={top}, right={right}, bottom={bottom}, view={view_width}x{view_height}",
        flush=True
    )

    return "ROI_RECEIVED"


def handle_command(command):
    command = command.strip()
    upper = command.upper()

    with state_lock:
        state["last_command"] = command
        state["count"] += 1

    if upper == "":
        return "EMPTY_COMMAND"

    if upper == "PING":
        print("[CMD] PING", flush=True)
        return "PONG"

    if upper == "START":
        return action_start()

    if upper == "STOP":
        return action_stop()

    if upper in ("CLEAR_ROI", "ROI_CLEAR", "CLEAR_TRACK"):
        return clear_roi_file()

    if upper.startswith("ROI,"):
        return handle_roi(command)

    if upper in ("UP", "UP_2M", "UP_START", "UP_HOLD"):
        with state_lock:
            if not state["started"]:
                return "REJECTED_NOT_STARTED"

            if state["landing"]:
                return "REJECTED_LANDING"

            state["tracking"] = False

        set_rc(
            roll=RC_MID,
            pitch=RC_MID,
            yaw=RC_MID,
            throttle=THROTTLE_CLIMB_SLOW,
            mode="CLIMB_SLOW"
        )

        print("[CMD] UP -> slow climb", flush=True)
        return "CLIMB_SLOW"

    if upper == "UP_STOP":
        with state_lock:
            if not state["started"]:
                return "REJECTED_NOT_STARTED"

            if state["landing"]:
                return "REJECTED_LANDING"

        set_rc(
            roll=RC_MID,
            pitch=RC_MID,
            yaw=RC_MID,
            throttle=THROTTLE_HOVER_EST,
            mode="HOVER_EST"
        )

        print("[CMD] UP_STOP -> hover estimate", flush=True)
        return "UP_STOP_HOVER"

    if upper in ("DOWN", "DOWN_START", "DOWN_HOLD"):
        with state_lock:
            if not state["started"]:
                return "REJECTED_NOT_STARTED"

            if state["landing"]:
                return "REJECTED_LANDING"

            state["tracking"] = False

        set_rc(
            roll=RC_MID,
            pitch=RC_MID,
            yaw=RC_MID,
            throttle=THROTTLE_DESCEND_SLOW,
            mode="DESCEND_SLOW"
        )

        print("[CMD] DOWN -> slow descend", flush=True)
        return "DESCEND_SLOW"

    if upper == "DOWN_STOP":
        with state_lock:
            if not state["started"]:
                return "REJECTED_NOT_STARTED"

            if state["landing"]:
                return "REJECTED_LANDING"

        set_rc(
            roll=RC_MID,
            pitch=RC_MID,
            yaw=RC_MID,
            throttle=THROTTLE_HOVER_EST,
            mode="HOVER_EST"
        )

        print("[CMD] DOWN_STOP -> hover estimate", flush=True)
        return "DOWN_STOP_HOVER"

    if upper in ("RIGHT", "YAW_RIGHT_START", "YAW_RIGHT_HOLD"):
        with state_lock:
            if not state["started"]:
                return "REJECTED_NOT_STARTED"

            if state["landing"]:
                return "REJECTED_LANDING"

        set_rc(
            yaw=YAW_RIGHT_SLOW,
            mode="YAW_RIGHT"
        )

        print("[CMD] RIGHT -> yaw right slow", flush=True)
        return "YAW_RIGHT"

    if upper in ("LEFT", "YAW_LEFT_START", "YAW_LEFT_HOLD"):
        with state_lock:
            if not state["started"]:
                return "REJECTED_NOT_STARTED"

            if state["landing"]:
                return "REJECTED_LANDING"

        set_rc(
            yaw=YAW_LEFT_SLOW,
            mode="YAW_LEFT"
        )

        print("[CMD] LEFT -> yaw left slow", flush=True)
        return "YAW_LEFT"

    if upper == "YAW_STOP":
        with state_lock:
            if not state["started"]:
                return "REJECTED_NOT_STARTED"

            landing = state["landing"]

        set_rc(
            yaw=RC_MID,
            mode="YAW_STOP_DURING_LANDING" if landing else "YAW_STOP"
        )

        print("[CMD] YAW_STOP", flush=True)
        return "YAW_STOP"

    if upper in ("TRACK_ON", "TRACK_ON_HOLD_ALT", "PAD_TRACK_ON"):
        with state_lock:
            if not state["started"]:
                return "REJECTED_NOT_STARTED"

            if state["landing"]:
                return "REJECTED_LANDING"

            state["tracking"] = True

        set_rc(
            roll=RC_MID,
            pitch=RC_MID,
            yaw=RC_MID,
            throttle=THROTTLE_HOVER_EST,
            mode="TRACK_ON_PAD_LOCAL"
        )

        print("[CMD] TRACK_ON -> pad local tracking accepted, hover estimate", flush=True)
        return "TRACK_ON_PAD_LOCAL_ACCEPTED"

    if upper == "TRACK_OFF":
        with state_lock:
            was_tracking = state["tracking"]
            started = state["started"]
            landing = state["landing"]

            state["tracking"] = False
            state["target_selected"] = False
            state["last_roi"] = None

        clear_roi_file()

        if landing:
            set_rc(
                roll=RC_MID,
                pitch=RC_MID,
                yaw=RC_MID,
                mode="TRACK_OFF_DURING_LANDING_NO_THR_CHANGE"
            )

            print("[CMD] TRACK_OFF -> landing active, no throttle change", flush=True)
            return "TRACK_OFF_DURING_LANDING_NO_THR_CHANGE"

        if not started:
            print("[CMD] TRACK_OFF -> clear only, not started", flush=True)
            return "TRACK_OFF_CLEAR_ONLY"

        if not was_tracking:
            set_rc(
                roll=RC_MID,
                pitch=RC_MID,
                yaw=RC_MID,
                mode="TRACK_OFF_NO_ACTIVE_TRACK_NO_THR_CHANGE"
            )

            print("[CMD] TRACK_OFF -> no active tracking, no throttle change", flush=True)
            return "TRACK_OFF_NO_ACTIVE_TRACK_NO_THR_CHANGE"

        set_rc(
            roll=RC_MID,
            pitch=RC_MID,
            yaw=RC_MID,
            throttle=THROTTLE_HOVER_EST,
            mode="TRACK_OFF_HOVER_EST"
        )

        print("[CMD] TRACK_OFF -> active tracking off, hover estimate", flush=True)
        return "TRACK_OFF_HOVER_CLEAR"

    print(f"[CMD] UNKNOWN -> {command}", flush=True)
    return "UNKNOWN_COMMAND"


def udp_server_loop():
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.bind((UDP_LISTEN_IP, UDP_LISTEN_PORT))

    print("===================================", flush=True)
    print(" MAIN DRONE FC BRIDGE", flush=True)
    print("===================================", flush=True)
    print(f"UDP listen : {UDP_LISTEN_IP}:{UDP_LISTEN_PORT}", flush=True)
    print(f"ACK port   : {ACK_PORT}", flush=True)
    print(f"FC UART    : {FC_PORT} @ {FC_BAUD}", flush=True)
    print("Commands   : START STOP UP DOWN LEFT RIGHT TRACK_ON TRACK_OFF YAW_STOP", flush=True)
    print("Mode       : Pad local ML tracking accepted", flush=True)
    print("Landing    : smooth from current throttle, no throttle jump", flush=True)
    print("TRACK_OFF  : no throttle change when tracking is already false", flush=True)
    print("===================================", flush=True)

    while True:
        try:
            data, addr = sock.recvfrom(2048)
            client_ip, client_port = addr

            command = data.decode("utf-8", errors="ignore").strip()

            with state_lock:
                state["last_client_ip"] = client_ip

            print()
            print(f"[RX] {client_ip}:{client_port} -> {command}", flush=True)

            result = handle_command(command)
            ack = make_ack(command, result)

            sock.sendto(
                ack.encode("utf-8"),
                (client_ip, ACK_PORT)
            )

            print(f"[TX] {ack}", flush=True)

        except KeyboardInterrupt:
            print("[UDP] stopped", flush=True)
            break

        except Exception as e:
            print(f"[UDP ERROR] {e}", flush=True)


def main():
    print("===================================", flush=True)
    print(" FC BRIDGE STARTING", flush=True)
    print("===================================", flush=True)

    init_fc()

    threading.Thread(target=fc_loop, daemon=True).start()
    udp_server_loop()


if __name__ == "__main__":
    main()