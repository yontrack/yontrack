# Base image of the backend image, which Jib builds on top of it (see `backendBaseImage` in
# ontrack-ui/build.gradle.kts).
#
# #2218 Take the Alpine security fixes published since Azul built its image. Jib only adds layers
# and cannot run a command, so without this stage the backend image kept the OS packages of the day
# the floating `azul/zulu-openjdk-alpine:25` tag was last pushed (busybox 1.38.0-r9, when Alpine
# already had r13), while the UI image took them through its own `apk upgrade` (#1811).
FROM azul/zulu-openjdk-alpine:25

RUN apk upgrade --no-cache
