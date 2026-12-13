#!/usr/bin/env bash
set -euo pipefail
# Test videosu Android test APK'sına girer; kullanıcı APK'sına eklenmez.
if command -v ffmpeg >/dev/null; then
  FFMPEG_BIN="$(command -v ffmpeg)"
else
  # Use an isolated CI-only environment if the runner apt mirror lacks ffmpeg.
  python3 -m venv "${RUNNER_TEMP:-/tmp}/xiptv-ffmpeg-venv"
  "${RUNNER_TEMP:-/tmp}/xiptv-ffmpeg-venv/bin/pip" install -q imageio-ffmpeg==0.6.0
  FFMPEG_BIN="$("${RUNNER_TEMP:-/tmp}/xiptv-ffmpeg-venv/bin/python" -c 'import imageio_ffmpeg; print(imageio_ffmpeg.get_ffmpeg_exe())')"
fi
mkdir -p android/app/src/androidTest/assets
"$FFMPEG_BIN" -loglevel error -f lavfi -i 'testsrc2=size=320x180:rate=15' -f lavfi -i 'anullsrc=channel_layout=mono:sample_rate=22050' -t 30 -c:v libx264 -preset ultrafast -crf 35 -pix_fmt yuv420p -c:a aac -b:a 24k -movflags +faststart -y android/app/src/androidTest/assets/player-smoke.mp4

assets=android/app/src/androidTest/assets
printf '1\n00:00:00,100 --> 00:00:25,000\nMerhaba\n' > "$assets/player-smoke.tr.srt"
printf 'WEBVTT\n\n00:00:00.100 --> 00:00:25.000\nHello\n' > "$assets/player-smoke.en.vtt"
for ext in mkv mp4; do
  codec=srt
  if [[ "$ext" == mp4 ]]; then codec=mov_text; fi
  "$FFMPEG_BIN" -loglevel error -y -i "$assets/player-smoke.mp4" -i "$assets/player-smoke.tr.srt" -i "$assets/player-smoke.en.vtt" \
    -map 0:v -map 0:a -map 0:a -map 1:s -map 2:s -c copy -c:s "$codec" \
    -metadata:s:a:0 language=tur -metadata:s:a:1 language=eng -metadata:s:s:0 language=tur -metadata:s:s:1 language=eng "$assets/multi.$ext"
done

# Local VOD manifests use relative URIs, so the emulator needs no IPTV credentials.
mkdir -p "$assets/streams"
"$FFMPEG_BIN" -loglevel error -y -i "$assets/multi.mkv" -map 0:v -map 0:a -c copy "$assets/streams/movie.ts"
"$FFMPEG_BIN" -loglevel error -y -i "$assets/multi.mkv" -map 0:v -map 0:a -c copy -f dash \
  -adaptation_sets "id=0,streams=v id=1,streams=1 id=2,streams=2" "$assets/streams/movie.mpd"
"$FFMPEG_BIN" -loglevel error -y -i "$assets/multi.mkv" -map 0:v -map 0:a -c copy -f hls \
  -hls_playlist_type vod -master_pl_name master.m3u8 \
  -var_stream_map "v:0,agroup:sound a:0,agroup:sound,language:tur,default:yes a:1,agroup:sound,language:eng,default:no" \
  "$assets/streams/playlist_%v.m3u8"
# Some FFmpeg builds omit the video variant when using stream copy without a bitrate.
# Pin the master explicitly while keeping the actual encoded streams and VOD segments.
cat > "$assets/streams/master.m3u8" <<'M3U'
#EXTM3U
#EXT-X-VERSION:3
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="Türkçe",DEFAULT=YES,AUTOSELECT=YES,LANGUAGE="tr",URI="playlist_1.m3u8"
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",NAME="English",DEFAULT=NO,AUTOSELECT=YES,LANGUAGE="en",URI="playlist_2.m3u8"
#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=320x180,CODECS="avc1.42c00c,mp4a.40.2",AUDIO="audio"
playlist_0.m3u8
M3U
for index in 0 1 2; do
  playlist="$assets/streams/playlist_$index.m3u8"
  grep -q '^#EXT-X-ENDLIST' "$playlist"
  grep -q '^#EXTINF:' "$playlist"
  while read -r segment; do test -s "$assets/streams/$segment"; done < <(grep -v '^#' "$playlist")
done
