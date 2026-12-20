#!/vendor/bin/sh
# OpenPod SP8096: no cellular radio. The LG msm8996-common init.qcom.sh requires an
# init.radio.sh from the device tree; on the Pod there is nothing to set up.
exit 0
