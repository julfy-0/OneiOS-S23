# Touch ID prototype (SM-S911U1, iOS 27.2.1)

This is Touch ID (fingerprint), not Face ID. TouchServer.java checks the finger
through Android's fingerprint HAL and answers the iOS shim
(userland/ikernel-faceid/faceid.m) on 127.0.0.1:8765.

- Fingers are enrolled in One UI. The passcode is typed once after iOS starts.
- Unlock by finger was tested with TouchServer started over adb.
- KernelSU autostart is not yet verified inside iOS.
- Not a security feature: another process can take the port and answer MATCH.
- faceid.m still sends debug LOG lines to TouchServer.
