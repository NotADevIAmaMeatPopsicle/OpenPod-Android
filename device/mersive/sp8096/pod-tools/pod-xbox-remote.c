/*
 * pod-xbox-remote.c - Lightweight Xbox Controller -> Android TV Remote + Mouse daemon
 *
 * Grabs connected Microsoft Xbox controllers via EVIOCGRAB and re-emits them
 * through /dev/uinput as real Android TV remote keys (so NestedScrollView in
 * Android Settings highlights rows properly instead of scroll-wheeling) plus
 * a smooth 60 Hz right-stick mouse cursor with couch-safe trigger clicks.
 *
 * License: Apache-2.0
 */

#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <math.h>
#include <poll.h>
#include <signal.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <sys/ioctl.h>
#include <time.h>
#include <unistd.h>

#ifndef KEY_APPSELECT
#define KEY_APPSELECT 0x244 /* 580 -> APP_SWITCH in Generic.kl */
#endif

#ifndef KEY_SELECT
#define KEY_SELECT 0x161 /* 353 -> DPAD_CENTER in Generic.kl */
#endif

#ifndef KEY_PROGRAM
#define KEY_PROGRAM 0x16a /* 362 -> GUIDE in Generic.kl */
#endif

#ifndef BTN_SOUTH
#define BTN_SOUTH 0x130
#endif
#ifndef BTN_EAST
#define BTN_EAST 0x131
#endif
#ifndef BTN_NORTH
#define BTN_NORTH 0x133
#endif
#ifndef BTN_WEST
#define BTN_WEST 0x134
#endif

#define INPUT_DIR           "/dev/input"
#define XBOX_VENDOR_ID      0x045e
#define MOUSE_IDLE_MS       8000ULL
#define MOUSE_DEADZONE      0.18
#define MOUSE_TICK_MS       16
#define LSTICK_ON           0.50
#define LSTICK_OFF          0.30
#define TRIGGER_THRESHOLD   0.50

static const uint16_t k_xbox_products[] = {
    0x0b22, /* Xbox Elite Wireless Controller Series 2 (BLE) */
    0x0b13, /* Xbox Wireless Controller Series X|S (BLE) */
    0x0b20, /* Xbox Elite / Series X|S variant */
    0x02fd, /* Xbox One Controller Model 1708 (BT) */
    0x02e0, /* Xbox One S Controller (BT) */
    0x0b12, /* Xbox Series X|S Controller (USB) */
};

struct axis_range {
    int32_t min;
    int32_t max;
    bool valid;
};

static volatile sig_atomic_t g_running = 1;

static void on_sig(int sig) {
    (void)sig;
    g_running = 0;
}

static uint64_t now_ms(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0)
        return 0;
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)(ts.tv_nsec / 1000000L);
}

static bool is_supported_xbox(const struct input_id *id) {
    if (id->vendor != XBOX_VENDOR_ID)
        return false;
    for (size_t i = 0; i < sizeof(k_xbox_products) / sizeof(k_xbox_products[0]); i++) {
        if (id->product == k_xbox_products[i])
            return true;
    }
    return false;
}

static int find_xbox_event(char *out_path, size_t out_len) {
    DIR *dir = opendir(INPUT_DIR);
    if (!dir)
        return -1;

    struct dirent *de;
    while ((de = readdir(dir)) != NULL) {
        if (strncmp(de->d_name, "event", 5) != 0)
            continue;

        char path[512];
        snprintf(path, sizeof(path), INPUT_DIR "/%s", de->d_name);

        int fd = open(path, O_RDONLY | O_NONBLOCK);
        if (fd < 0)
            continue;

        struct input_id id;
        memset(&id, 0, sizeof(id));
        if (ioctl(fd, EVIOCGID, &id) == 0 && is_supported_xbox(&id)) {
            /* Verify it isn't our own virtual device */
            snprintf(out_path, out_len, "%s", path);
            close(fd);
            closedir(dir);
            return 0;
        }
        close(fd);
    }

    closedir(dir);
    return -1;
}

static void query_axis(int fd, int abs_code, struct axis_range *r,
                       int32_t fb_min, int32_t fb_max) {
    struct input_absinfo ai;
    memset(&ai, 0, sizeof(ai));
    if (ioctl(fd, EVIOCGABS(abs_code), &ai) == 0 && ai.maximum > ai.minimum) {
        r->min = ai.minimum;
        r->max = ai.maximum;
        r->valid = true;
    } else {
        r->min = fb_min;
        r->max = fb_max;
        r->valid = false;
    }
}

static double norm_centered(int32_t val, const struct axis_range *r) {
    double half = (double)(r->max - r->min) * 0.5;
    if (half <= 0.0)
        return 0.0;
    double mid = (double)r->min + half;
    double n = ((double)val - mid) / half;
    if (n < -1.0) n = -1.0;
    if (n > 1.0) n = 1.0;
    return n;
}

static double norm_trigger(int32_t val, const struct axis_range *r) {
    double span = (double)(r->max - r->min);
    if (span <= 0.0)
        return 0.0;
    double n = ((double)val - (double)r->min) / span;
    if (n < 0.0) n = 0.0;
    if (n > 1.0) n = 1.0;
    return n;
}

static int init_uinput(void) {
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0)
        fd = open("/dev/input/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0)
        return -1;

    ioctl(fd, UI_SET_EVBIT, EV_KEY);
    ioctl(fd, UI_SET_EVBIT, EV_REL);
    ioctl(fd, UI_SET_EVBIT, EV_SYN);

    ioctl(fd, UI_SET_RELBIT, REL_X);
    ioctl(fd, UI_SET_RELBIT, REL_Y);

    const int keys[] = {
        KEY_UP, KEY_DOWN, KEY_LEFT, KEY_RIGHT,
        KEY_SELECT, KEY_BACK, KEY_HOMEPAGE, KEY_MENU, KEY_APPSELECT,
        KEY_PLAYPAUSE, KEY_PROGRAM,
        KEY_VOLUMEDOWN, KEY_VOLUMEUP, KEY_MUTE, KEY_SEARCH,
        BTN_LEFT, BTN_RIGHT
    };
    for (size_t i = 0; i < sizeof(keys) / sizeof(keys[0]); i++) {
        ioctl(fd, UI_SET_KEYBIT, keys[i]);
    }

    struct uinput_user_dev uidev;
    memset(&uidev, 0, sizeof(uidev));
    snprintf(uidev.name, UINPUT_MAX_NAME_SIZE, "Solstice Pod Xbox TV Remote");
    uidev.id.bustype = BUS_VIRTUAL;
    uidev.id.vendor  = 0x18d1;
    uidev.id.product = 0x8097;
    uidev.id.version = 1;

    if (write(fd, &uidev, sizeof(uidev)) < 0 || ioctl(fd, UI_DEV_CREATE) < 0) {
        close(fd);
        return -1;
    }
    return fd;
}

static bool write_ev(int ufd, uint16_t type, uint16_t code, int32_t value) {
    struct input_event ev;
    memset(&ev, 0, sizeof(ev));
    ev.type = type;
    ev.code = code;
    ev.value = value;
    return write(ufd, &ev, sizeof(ev)) == (ssize_t)sizeof(ev);
}

static void sync_ev(int ufd) {
    (void)write_ev(ufd, EV_SYN, SYN_REPORT, 0);
}

static void emit_key(int ufd, int code, int val) {
    if (write_ev(ufd, EV_KEY, (uint16_t)code, val))
        sync_ev(ufd);
}

static void update_dir(int ufd, int code, bool *cur, bool next) {
    if (*cur != next) {
        *cur = next;
        emit_key(ufd, code, next ? 1 : 0);
    }
}

static int map_button(uint16_t code) {
    switch (code) {
        case BTN_SOUTH:    return KEY_SELECT;      /* A -> DPAD_CENTER (353) */
        case BTN_EAST:     return KEY_BACK;        /* B -> BACK (158) */
        case BTN_NORTH:    return KEY_PLAYPAUSE;   /* X -> MEDIA_PLAY_PAUSE (164) */
        case BTN_WEST:     return KEY_PROGRAM;     /* Y -> GUIDE (362) */
        case BTN_TL:       return KEY_VOLUMEDOWN;  /* LB -> VOLUME_DOWN (114) */
        case BTN_TR:       return KEY_VOLUMEUP;    /* RB -> VOLUME_UP (115) */
        case BTN_SELECT:   return KEY_APPSELECT;   /* View -> APP_SWITCH (580) */
        case KEY_BACK:     return KEY_APPSELECT;   /* View (older BT FW) -> APP_SWITCH */
        case BTN_START:    return KEY_MENU;        /* Menu -> MENU (139) */
        case BTN_MODE:     return KEY_HOMEPAGE;    /* Xbox -> HOME (172) */
        case KEY_HOMEPAGE: return KEY_HOMEPAGE;    /* Xbox (older BT FW) -> HOME */
        case BTN_THUMBL:   return KEY_MUTE;        /* L3 -> VOLUME_MUTE (113) */
        case BTN_THUMBR:   return BTN_LEFT;        /* R3 -> Mouse Left Click (272) */
        case KEY_RECORD:   return KEY_SEARCH;      /* Share -> SEARCH (217) */
        default:           return -1;
    }
}

static void run_controller_session(const char *ev_path) {
    int efd = open(ev_path, O_RDONLY | O_NONBLOCK);
    if (efd < 0)
        return;

    if (ioctl(efd, EVIOCGRAB, 1) < 0) {
        close(efd);
        return;
    }

    int ufd = init_uinput();
    if (ufd < 0) {
        (void)ioctl(efd, EVIOCGRAB, 0);
        close(efd);
        return;
    }

    struct axis_range r_lx, r_ly, r_rz_x, r_rz_y, r_rx, r_ry, r_gas, r_brake;
    query_axis(efd, ABS_X, &r_lx, 0, 65535);
    query_axis(efd, ABS_Y, &r_ly, 0, 65535);
    query_axis(efd, ABS_Z, &r_rz_x, 0, 65535);
    query_axis(efd, ABS_RZ, &r_rz_y, 0, 65535);
    query_axis(efd, ABS_RX, &r_rx, 0, 65535);
    query_axis(efd, ABS_RY, &r_ry, 0, 65535);
    query_axis(efd, ABS_GAS, &r_gas, 0, 1023);
    query_axis(efd, ABS_BRAKE, &r_brake, 0, 1023);

    bool use_z_rz = (r_rz_x.valid && r_rz_y.valid);

    int32_t hat_x = 0, hat_y = 0;
    double l_x = 0.0, l_y = 0.0;
    double r_x = 0.0, r_y = 0.0;
    bool ls_left = false, ls_right = false, ls_up = false, ls_down = false;
    bool out_left = false, out_right = false, out_up = false, out_down = false;
    bool rt_pressed = false, lt_pressed = false;

    double acc_x = 0.0, acc_y = 0.0;
    uint64_t last_mouse_ms = 0;
    uint64_t last_tick_ms = now_ms();

    /* Track mapped pressed keys so we can release them cleanly on disconnect */
    uint8_t key_down[KEY_MAX + 1];
    memset(key_down, 0, sizeof(key_down));

    struct pollfd pfd = { .fd = efd, .events = POLLIN | POLLERR | POLLHUP };

    while (g_running) {
        bool mouse_active = (fabs(r_x) > MOUSE_DEADZONE) || (fabs(r_y) > MOUSE_DEADZONE);
        int timeout_ms = mouse_active ? MOUSE_TICK_MS : -1;

        int pr = poll(&pfd, 1, timeout_ms);
        if (pr < 0) {
            if (errno == EINTR)
                continue;
            break;
        }

        if (pr > 0) {
            if (pfd.revents & (POLLERR | POLLHUP | POLLNVAL))
                break;

            struct input_event evs[64];
            ssize_t n;
            bool disconnected = false;
            while ((n = read(efd, evs, sizeof(evs))) > 0) {
                size_t cnt = (size_t)n / sizeof(struct input_event);
                for (size_t i = 0; i < cnt; i++) {
                    const struct input_event *ev = &evs[i];
                    if (ev->type == EV_KEY) {
                        int mapped = map_button(ev->code);
                        if (mapped >= 0 && mapped <= KEY_MAX) {
                            if (ev->value == 0 || ev->value == 1) {
                                bool down = (ev->value == 1);
                                if (key_down[mapped] != (uint8_t)down) {
                                    key_down[mapped] = (uint8_t)down;
                                    emit_key(ufd, mapped, ev->value);
                                }
                            }
                        }
                    } else if (ev->type == EV_ABS) {
                        switch (ev->code) {
                            case ABS_HAT0X:
                                hat_x = ev->value;
                                break;
                            case ABS_HAT0Y:
                                hat_y = ev->value;
                                break;
                            case ABS_X:
                                l_x = norm_centered(ev->value, &r_lx);
                                if (!ls_left && l_x <= -LSTICK_ON) ls_left = true;
                                else if (ls_left && l_x >= -LSTICK_OFF) ls_left = false;
                                if (!ls_right && l_x >= LSTICK_ON) ls_right = true;
                                else if (ls_right && l_x <= LSTICK_OFF) ls_right = false;
                                break;
                            case ABS_Y:
                                l_y = norm_centered(ev->value, &r_ly);
                                if (!ls_up && l_y <= -LSTICK_ON) ls_up = true;
                                else if (ls_up && l_y >= -LSTICK_OFF) ls_up = false;
                                if (!ls_down && l_y >= LSTICK_ON) ls_down = true;
                                else if (ls_down && l_y <= LSTICK_OFF) ls_down = false;
                                break;
                            case ABS_Z:
                                if (use_z_rz) r_x = norm_centered(ev->value, &r_rz_x);
                                break;
                            case ABS_RZ:
                                if (use_z_rz) r_y = norm_centered(ev->value, &r_rz_y);
                                break;
                            case ABS_RX:
                                if (!use_z_rz) r_x = norm_centered(ev->value, &r_rx);
                                break;
                            case ABS_RY:
                                if (!use_z_rz) r_y = norm_centered(ev->value, &r_ry);
                                break;
                            case ABS_GAS: {
                                double tv = norm_trigger(ev->value, &r_gas);
                                bool want = (tv > TRIGGER_THRESHOLD);
                                uint64_t t = now_ms();
                                if (want && !rt_pressed && last_mouse_ms > 0 &&
                                    t >= last_mouse_ms && (t - last_mouse_ms) <= MOUSE_IDLE_MS) {
                                    rt_pressed = true;
                                    emit_key(ufd, BTN_LEFT, 1);
                                } else if (!want && rt_pressed) {
                                    rt_pressed = false;
                                    emit_key(ufd, BTN_LEFT, 0);
                                }
                                break;
                            }
                            case ABS_BRAKE: {
                                double tv = norm_trigger(ev->value, &r_brake);
                                bool want = (tv > TRIGGER_THRESHOLD);
                                uint64_t t = now_ms();
                                if (want && !lt_pressed && last_mouse_ms > 0 &&
                                    t >= last_mouse_ms && (t - last_mouse_ms) <= MOUSE_IDLE_MS) {
                                    lt_pressed = true;
                                    emit_key(ufd, BTN_RIGHT, 1);
                                } else if (!want && lt_pressed) {
                                    lt_pressed = false;
                                    emit_key(ufd, BTN_RIGHT, 0);
                                }
                                break;
                            }
                            default:
                                break;
                        }
                    }
                }
                update_dir(ufd, KEY_LEFT,  &out_left,  (hat_x < 0) || ls_left);
                update_dir(ufd, KEY_RIGHT, &out_right, (hat_x > 0) || ls_right);
                update_dir(ufd, KEY_UP,    &out_up,    (hat_y < 0) || ls_up);
                update_dir(ufd, KEY_DOWN,  &out_down,  (hat_y > 0) || ls_down);
            }
            if (n < 0 && errno != EAGAIN && errno != EWOULDBLOCK)
                disconnected = true;
            if (disconnected)
                break;
        }

        uint64_t t = now_ms();
        bool moving = (fabs(r_x) > MOUSE_DEADZONE) || (fabs(r_y) > MOUSE_DEADZONE);
        if (moving) {
            double dt = (t >= last_tick_ms) ? (double)(t - last_tick_ms) / 16.0 : 1.0;
            if (dt > 4.0) dt = 1.0;
            if (dt < 0.25) dt = 0.25;

            if (fabs(r_x) > MOUSE_DEADZONE) {
                double s = (r_x > 0.0) ? 1.0 : -1.0;
                double m = (fabs(r_x) - MOUSE_DEADZONE) / (1.0 - MOUSE_DEADZONE);
                acc_x += s * (m * m * 14.0 + m * 4.0) * dt;
            } else {
                acc_x = 0.0;
            }

            if (fabs(r_y) > MOUSE_DEADZONE) {
                double s = (r_y > 0.0) ? 1.0 : -1.0;
                double m = (fabs(r_y) - MOUSE_DEADZONE) / (1.0 - MOUSE_DEADZONE);
                acc_y += s * (m * m * 14.0 + m * 4.0) * dt;
            } else {
                acc_y = 0.0;
            }

            int dx = (int)acc_x;
            int dy = (int)acc_y;
            if (dx != 0 || dy != 0) {
                acc_x -= (double)dx;
                acc_y -= (double)dy;
                bool wrote = false;
                if (dx != 0) wrote |= write_ev(ufd, EV_REL, REL_X, dx);
                if (dy != 0) wrote |= write_ev(ufd, EV_REL, REL_Y, dy);
                if (wrote) {
                    sync_ev(ufd);
                    last_mouse_ms = t;
                }
            }
        } else {
            acc_x = 0.0;
            acc_y = 0.0;
        }
        last_tick_ms = t;
    }

    /* Release any held keys/buttons cleanly */
    update_dir(ufd, KEY_LEFT,  &out_left,  false);
    update_dir(ufd, KEY_RIGHT, &out_right, false);
    update_dir(ufd, KEY_UP,    &out_up,    false);
    update_dir(ufd, KEY_DOWN,  &out_down,  false);
    if (rt_pressed) emit_key(ufd, BTN_LEFT, 0);
    if (lt_pressed) emit_key(ufd, BTN_RIGHT, 0);
    for (int k = 0; k <= KEY_MAX; k++) {
        if (key_down[k]) emit_key(ufd, k, 0);
    }

    (void)ioctl(ufd, UI_DEV_DESTROY);
    close(ufd);
    (void)ioctl(efd, EVIOCGRAB, 0);
    close(efd);
}

int main(void) {
    signal(SIGTERM, on_sig);
    signal(SIGINT, on_sig);

    int ifd = inotify_init1(IN_NONBLOCK | IN_CLOEXEC);
    int wd = -1;
    if (ifd >= 0) {
        wd = inotify_add_watch(ifd, INPUT_DIR, IN_CREATE | IN_ATTRIB);
    }

    while (g_running) {
        char path[512];
        if (find_xbox_event(path, sizeof(path)) == 0) {
            run_controller_session(path);
            if (!g_running)
                break;
            usleep(200000);
            continue;
        }

        if (ifd >= 0 && wd >= 0) {
            struct pollfd ipfd = { .fd = ifd, .events = POLLIN };
            int pr = poll(&ipfd, 1, -1);
            if (pr > 0) {
                char buf[1024];
                while (read(ifd, buf, sizeof(buf)) > 0) {}
                usleep(100000);
            }
        } else {
            sleep(2);
        }
    }

    if (ifd >= 0) {
        if (wd >= 0)
            inotify_rm_watch(ifd, wd);
        close(ifd);
    }
    return 0;
}
