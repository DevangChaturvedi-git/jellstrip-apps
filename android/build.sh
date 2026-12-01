#!/bin/bash
# builds both phone apps in the TV home screen's Docker image:
#   full  (JellsTrip + adi@yt, yours)        -> /opt/homestack/adiyt/jellstrip.apk  (sent to your phones by the hub)
#   share (adi@yt alone, for anyone you give it to) -> /opt/homestack/adiyt/adi-yt.apk + adi-yt.json (the app checks it for updates)
D=/opt/homestack/apps/jellstrip-android
docker run --rm --memory=3584m --memory-swap=3584m --cpus=2 --platform linux/amd64 -v $D:/repo -v cleanyourtv-gradle:/gradle -w /repo -e ANDROID_USER_HOME=/gradle/.android \
  cleanyourtv-android-build nice -n 15 sh ./gradlew --no-daemon --console=plain -q assembleFullRelease assembleShareRelease > $D/build.log 2>&1
r=$?
if [ $r = 0 ]; then
  cp $D/app/build/outputs/apk/full/release/app-full-release.apk /opt/homestack/adiyt/jellstrip.apk
  cp $D/app/build/outputs/apk/share/release/app-share-release.apk /opt/homestack/adiyt/adi-yt.apk
  vc=$(grep -o "versionCode [0-9]*" $D/app/build.gradle | grep -o "[0-9]*"); vn=$(grep -o "versionName '[^']*'" $D/app/build.gradle | cut -d"'" -f2)
  printf '{"code":%s,"name":"%s"}\n' "$vc" "$vn" > /opt/homestack/adiyt/adi-yt.json
  printf '{"code":%s,"name":"%s"}\n' "$vc" "$vn" > /opt/homestack/adiyt/jellstrip.json
  # send the new JellsTrip to your own phones through the hub: a notification on the phone, tap to install
  docker exec -i homestack-proxy-1 curl -s -X POST -H "Content-Type: application/vnd.android.package-archive" --data-binary @- \
    "http://jellstrip-hub:8098/file?name=JellsTrip-$vn.apk&type=application/vnd.android.package-archive" < $D/app/build/outputs/apk/full/release/app-full-release.apk > /tmp/jt-up.json
  for ph in $(docker exec homestack-proxy-1 curl -s http://jellstrip-hub:8098/devices | python3 -c "import json,sys;[print(d['id']) for d in json.load(sys.stdin)['devices'] if d.get('kind')=='phone']"); do
    python3 -c "import json;f=json.load(open('/tmp/jt-up.json'));print(json.dumps({'to':'$ph','from':'server','fromName':'JellsTrip update','type':'share','what':'file','file':f}))" \
      | docker exec -i homestack-proxy-1 curl -s -X POST -H Content-Type:application/json --data-binary @- http://jellstrip-hub:8098/send >> $D/build.log
  done
  echo BUILD-OK >> $D/build.log
else echo BUILD-FAIL >> $D/build.log; fi
