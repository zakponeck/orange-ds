#!/usr/bin/env bash
# Orange DS — compila núcleo melonDS libretro (GPL-3.0) + puente propio
# + APK universal firmado: arm64-v8a/x86_64 con JIT, armeabi-v7a/x86
# con intérprete (melonDS no tiene JIT de 32 bits).
# v2.32: dialogos tardios seguros, posiciones saneadas, novedades en Ajustes.
# v2.31: pulido doble-toque/menus, pausa al editar controles, clamp con insets seguros, pruebas JVM en build.
# v2.30: selector resolucion de presentacion Original/480p/720p/1080p suave en Ajustes (biblioteca, por juego y en partida; interno 1x honesto, intermedio bilineal Canvas/GPU).
# v2.29: ocultar/mostrar boton por boton (👁 en CONTROLES y Editar controles, fantasma en editor, por perfil/orientacion, menu nunca oculto).
# v2.28: estilos de controles DS original/GBA/Neon/Cristal, colores, formas, palanca analogica y boton captura.
# v2.27: ZIP/RAR/7z sin duplicar (referencias al original, un temporal en cache al jugar, Liberar espacio).
# v2.26: aleatorio en vista actual, limpiar busqueda/filtros, tamano visible, tecla Buscar cierra teclado.
# v2.25: rewind un solo hilo, mando desconectado suelta todo.
# v2.24: pulido multitactil/audio-foco/ritmo/importacion atomica/permisos.
# v2.23: autostate seguro (marcador/cuarentena/migracion) + sidebar CONTINUAR.
# v2.22: audio recuperacion/diagnostico y controles verticales.
# v2.21: pulido biblioteca/arranque/insets/48dp/dialogos; nucleo/audio/frameskip/resolucion 1x intactos.
# v2.20: presentacion HD Bordes GLES3 (sharp-bilinear) + opcion visible resolucion interna 1x honesta; nucleo/audio intactos.
# v2.19: multijugador (invitación completa, reconexión, aviso juego/versión).
# v2.18: pulido (menos trabajo/frame, audio float, biblioteca 1 lectura, sidebar premium, 48dp).
# v2.17: frameskip real en el núcleo (ORANGE_DS_FRAMESKIP) + audio
# con más colchón y estiramiento anti-underrun.
# v2.16: portadas online solo al pedirlas, cámara DSi en vivo, filtro HD Suave+, compartir progreso RA, 4 skins nuevas (12 temas); sidebar de v2.15 conservada.
# v2.15: ajuste de menú (todo en barra lateral que se cierra, biblioteca arriba sin chips/botones sobre portadas, sin franja de borde que trague toques, compacto sin cuadros naranjas; solo interfaz).
# v2.14: diseño compacto premium, barra lateral deslizable, biblioteca arriba, sin cuadros naranjas, ROM importada visible/resaltada (solo interfaz).
# v2.13: skins nuevas, filtro Nitidez HD, presentación 4x, cámara DSi con foto (parche ORANGE_DS_DSI_CAM), textura/marco por juego, compartir sala, progreso RA.
# v2.12: pulido de interfaz/rendimiento (sin cambios de núcleo ni audio).
# v2.11: voz PCM real (parche ORANGE_DS_MIC_PCM abajo) sobre v2.10.
# v2.10: .so de 64 bits alineadas a página de 16 KB (equipos Android
# 15+ con página de 16 KB; en 4 KB sigue funcionando igual) y
# Commons Compress 1.27.1 + Commons IO 2.22.0.
# Requiere: JDK 17 (JAVA_HOME), Android NDK (ANDROID_NDK_HOME), SDK 35 (ANDROID_HOME).
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
MELONDS_COMMIT="4081e8358e66f1ea11879560be6b813dfeaab75a"
WORK="${WORK:-$ROOT/.build}"
mkdir -p "$WORK"
export PATH="$JAVA_HOME/bin:$PATH"

# Pruebas JVM de lógica pura (presentación honesta + guarda doble-toque).
if [ -f tests/PresentationModeTest.java ]; then
  TEST_OUT="$(mktemp -d)"
  javac -encoding UTF-8 -d "$TEST_OUT" \
    app/src/main/java/com/zakponeck/orangeds/PresentationMode.java \
    app/src/main/java/com/zakponeck/orangeds/TapGate.java \
    app/src/main/java/com/zakponeck/orangeds/PrefSanitize.java \
    tests/PresentationModeTest.java
  java -cp "$TEST_OUT" com.zakponeck.orangeds.PresentationModeTest
  rm -rf "$TEST_OUT"
fi

# 1) Núcleo melonDS fijado por commit (GPL-3.0, ver docs/LICENCIAS.md)
if [ ! -d "$ROOT/core/.git" ]; then
  git clone https://github.com/libretro/melonds.git "$ROOT/core"
  git -C "$ROOT/core" checkout -q "$MELONDS_COMMIT"
  git -C "$ROOT/core" submodule update --init --recursive --depth 1
fi
# Ajustes de compilación Android en nuestra copia (documentados en docs/LICENCIAS.md):
# - jni/Android.mk: ROOT_DIR absoluto para que ndk-build resuelva las fuentes.
# - src/dolphin/CommonFuncs.cpp: bionic usa la variante GNU de strerror_r.
# - jni/Android.mk: HAVE_WIFI=1 para multijugador local UDP de melonDS.
python3 - <<'PY'
p = 'core/jni/Android.mk'; s = open(p).read()
orig = s
s = s.replace('ROOT_DIR     := $(LOCAL_PATH)/..', 'ROOT_DIR     := $(abspath $(LOCAL_PATH)/..)')
if 'HAVE_WIFI' not in s:
    s = s.replace('HAVE_THREADS := 1', 'HAVE_THREADS := 1\nHAVE_WIFI := 1')
# Solo escribir si cambió: reescribir Android.mk en cada corrida hacía
# que ndk-build recompilara todo el núcleo siempre (v2.10).
if s != orig:
    open(p, 'w').write(s)
p = 'core/src/dolphin/CommonFuncs.cpp'; s = open(p).read()
if '__ANDROID__' not in s:
    s = s.replace('#if defined(__GLIBC__)', '#if defined(__ANDROID__) || defined(__GLIBC__)', 1)
    open(p, 'w').write(s)
PY

# Orange DS v2.4: sala multijugador en el núcleo (filtro por código/
# contraseña, relay del anfitrión e invitado unicast internet/VPN).
# Se aplica sobre la copia local del núcleo; el repo no versiona core/.
python3 - <<'PY'
import re
p = 'core/src/libretro/platform.cpp'; s = open(p).read()
if 'ORANGE_DS_MP_ROOM' not in s:
    if '#include <cstdlib>' not in s:
        s = s.replace('#include <cstring>', '#include <cstring>\n#include <cstdlib>\n#include <ctime>', 1)
    s = s.replace('socket_t MPSocket;', 'socket_t MPSocket = (socket_t)-1;', 1)
    new_mp = '''
   // ---- Orange DS: sala multijugador con código/contraseña ----
   // Modo 0: NiFi legacy broadcast (compatible melonDS).
   // Modo 1: sala LAN broadcast filtrada por hash sala+contraseña.
   // Modo 2: anfitrión/relay: broadcast LAN + unicast a invitados
   //         internet/VPN aprendidos; reenvía entre ellos (relay gratis
   //         en el teléfono anfitrión, sin servidor central).
   // Modo 3: invitado unicast al anfitrión (IP pública con puerto UDP
   //         7064 reenviado, o IP VPN tipo Tailscale).
   static int mpMode = 0;
   static u32 mpRoomHash = 0;
   static u32 mpPassHash = 0;
   static struct sockaddr_in mpPeer;
   static bool mpPeerValid = false;
   static char mpCfg[192] = "";
   struct MpKnown { struct sockaddr_in addr; long last; bool relay; bool used; };
   static MpKnown mpKnown[16];

   static bool mpIsRelayAddr(const struct sockaddr_in& a)
   {
      u32 ip = ntohl(a.sin_addr.s_addr);
      u32 o1 = ip >> 24, o2 = (ip >> 16) & 0xFF;
      if (o1 == 10 || o1 == 127) return false;
      if (o1 == 172 && o2 >= 16 && o2 <= 31) return false;
      if (o1 == 192 && o2 == 168) return false;
      if (o1 == 169 && o2 == 254) return false;
      return true; // pública o CGNAT/VPN 100.64/10: necesita unicast
   }
   static void mpRemember(const struct sockaddr_in& a, bool forceRelay)
   {
      long now = (long)time(NULL);
      int slot = -1; long oldest = now + 1;
      for (int i = 0; i < 16; i++)
      {
         if (mpKnown[i].used
             && mpKnown[i].addr.sin_addr.s_addr == a.sin_addr.s_addr
             && mpKnown[i].addr.sin_port == a.sin_port)
         {
            mpKnown[i].last = now;
            if (forceRelay) mpKnown[i].relay = true;
            return;
         }
         if (!mpKnown[i].used) { slot = i; break; }
         if (mpKnown[i].last < oldest) { oldest = mpKnown[i].last; slot = i; }
      }
      if (slot < 0) slot = 0;
      mpKnown[slot].addr = a;
      mpKnown[slot].last = now;
      mpKnown[slot].relay = forceRelay || mpIsRelayAddr(a);
      mpKnown[slot].used = true;
   }
   static void mpRefreshConfig()
   {
      const char* room = getenv("ORANGE_DS_MP_ROOM");
      const char* pass = getenv("ORANGE_DS_MP_PASS");
      const char* mode = getenv("ORANGE_DS_MP_MODE");
      const char* peer = getenv("ORANGE_DS_MP_PEER");
      char cfg[192];
      snprintf(cfg, sizeof(cfg), "%s|%s|%s|%s",
               room ? room : "", pass ? pass : "",
               mode ? mode : "0", peer ? peer : "");
      if (!strcmp(cfg, mpCfg)) return;
      strncpy(mpCfg, cfg, sizeof(mpCfg) - 1);
      mpCfg[sizeof(mpCfg) - 1] = 0;
      mpMode = mode ? atoi(mode) : 0;
      if (mpMode < 0 || mpMode > 3) mpMode = 0;
      mpRoomHash = room ? (u32)strtoul(room, NULL, 16) : 0;
      mpPassHash = pass ? (u32)strtoul(pass, NULL, 16) : 0;
      memset(mpKnown, 0, sizeof(mpKnown));
      memset(&mpPeer, 0, sizeof(mpPeer));
      mpPeerValid = false;
      if (peer && peer[0])
      {
         mpPeer.sin_family = AF_INET;
         mpPeer.sin_port = htons(7064);
         if (inet_pton(AF_INET, peer, &mpPeer.sin_addr) == 1)
         {
            mpPeerValid = true;
            mpRemember(mpPeer, true);
         }
      }
   }
   static void mpSendRaw(const u8* buf, int len, const struct sockaddr_in& dst)
   {
      if (MPSocket < 0) return;
      sendto(MPSocket, (const char*)buf, len, 0,
             (const sockaddr_t*)&dst, sizeof(dst));
   }
   static struct sockaddr_in mpBroadcastAddr()
   {
      struct sockaddr_in a;
      memset(&a, 0, sizeof(a));
      a.sin_family = AF_INET;
      a.sin_port = htons(7064);
      a.sin_addr.s_addr = htonl(INADDR_BROADCAST);
      return a;
   }

   bool MP_Init()
   {
      int opt_true = 1;
      mpRefreshConfig();
      if (MPSocket >= 0) return true;
      MPSocket = socket(AF_INET, SOCK_DGRAM, 0);
      if (MPSocket < 0) return false;
      if (setsockopt(MPSocket, SOL_SOCKET, SO_REUSEADDR,
                     (const char*)&opt_true, sizeof(int)) < 0)
      {
         closesocket(MPSocket); MPSocket = INVALID_SOCKET; return false;
      }
      struct sockaddr_in saddr;
      memset(&saddr, 0, sizeof(saddr));
      saddr.sin_family = AF_INET;
      saddr.sin_addr.s_addr = htonl(INADDR_ANY);
      saddr.sin_port = htons(7064);
      if (bind_socket(MPSocket, (sockaddr_t*)&saddr, sizeof(saddr)) < 0)
      {
         closesocket(MPSocket); MPSocket = INVALID_SOCKET; return false;
      }
      if (setsockopt(MPSocket, SOL_SOCKET, SO_BROADCAST,
                     (const char*)&opt_true, sizeof(int)) < 0)
      {
         closesocket(MPSocket); MPSocket = INVALID_SOCKET; return false;
      }
      int rcvbuf = 262144;
      setsockopt(MPSocket, SOL_SOCKET, SO_RCVBUF,
                 (const char*)&rcvbuf, sizeof(rcvbuf));
      MPSendAddr.sa_family = AF_INET;
      *(u32*)&MPSendAddr.sa_data[2] = htonl(INADDR_BROADCAST);
      *(u16*)&MPSendAddr.sa_data[0] = htons(7064);
      return true;
   }

   void MP_DeInit()
   {
      if (MPSocket >= 0) closesocket(MPSocket);
      MPSocket = INVALID_SOCKET;
      memset(mpKnown, 0, sizeof(mpKnown));
   }

   int MP_SendPacket(u8* data, int len)
   {
      if (MPSocket < 0) return 0;
      mpRefreshConfig();
      int header = mpMode > 0 ? 16 : 8;
      if (len > 2048 - header) return 0;
      *(u32*)&PacketBuffer[0] = htonl(0x4946494E); // NIFI
      PacketBuffer[4] = mpMode > 0 ? 2 : NIFI_VER;
      PacketBuffer[5] = 0; // bit0: paquete reenviado por relay
      *(u16*)&PacketBuffer[6] = htons((u16)len);
      if (header == 16)
      {
         *(u32*)&PacketBuffer[8] = htonl(mpRoomHash);
         *(u32*)&PacketBuffer[12] = htonl(mpPassHash);
      }
      memcpy(&PacketBuffer[header], data, len);
      int total = len + header;
      long now = (long)time(NULL);
      if (mpMode == 3 && mpPeerValid)
      {
         mpSendRaw(PacketBuffer, total, mpPeer);
      }
      else
      {
         mpSendRaw(PacketBuffer, total, mpBroadcastAddr());
         if (mpMode == 2)
         {
            for (int i = 0; i < 16; i++)
            {
               if (!mpKnown[i].used || !mpKnown[i].relay) continue;
               if (now - mpKnown[i].last > 60) { mpKnown[i].used = false; continue; }
               mpSendRaw(PacketBuffer, total, mpKnown[i].addr);
            }
         }
      }
      return len;
   }

   int MP_RecvPacket(u8* data, bool block)
   {
      if (MPSocket < 0) return 0;
      mpRefreshConfig();
      for (int attempt = 0; attempt < 32; attempt++)
      {
         fd_set fd;
         struct timeval tv;
         FD_ZERO(&fd);
         FD_SET(MPSocket, &fd);
         tv.tv_sec = 0;
         tv.tv_usec = block ? 5000 : 0;
         if (select(MPSocket + 1, &fd, 0, 0, &tv) <= 0) return 0;
         struct sockaddr_in fromAddr;
         socklen_t fromLen = sizeof(fromAddr);
         int rlen = recvfrom(MPSocket, (char*)PacketBuffer, 2048, 0,
                             (sockaddr_t*)&fromAddr, &fromLen);
         if (rlen < 8 + 24) continue;
         if (ntohl(*(u32*)&PacketBuffer[0]) != 0x4946494E) continue;
         int header;
         if (mpMode == 0)
         {
            if (PacketBuffer[4] != NIFI_VER) continue;
            header = 8;
         }
         else
         {
            if (PacketBuffer[4] != 2 || rlen < 16 + 24) continue;
            if (ntohl(*(u32*)&PacketBuffer[8]) != mpRoomHash) continue;
            if (ntohl(*(u32*)&PacketBuffer[12]) != mpPassHash) continue;
            // El anfitrión descarta su propio relay que vuelve por
            // broadcast; los demás sí lo aceptan (es el paquete del
            // invitado internet llegando a la LAN).
            if (mpMode == 2 && (PacketBuffer[5] & 1)) continue;
            header = 16;
         }
         int plen = rlen - header;
         if (ntohs(*(u16*)&PacketBuffer[6]) != plen) continue;
         mpRemember(fromAddr, false);
         if (mpMode == 3)
         {
            // Responder al endpoint real del anfitrión (NAT incluido).
            mpPeer = fromAddr;
            mpPeerValid = true;
         }
         if (mpMode == 2 && !(PacketBuffer[5] & 1))
         {
            // Relay: copia marcada para no crear bucles. Si vino de
            // internet/VPN también va a la LAN por broadcast; si vino
            // de la LAN, la LAN ya lo recibió y solo va a internet.
            PacketBuffer[5] |= 1;
            bool fromRelay = mpIsRelayAddr(fromAddr);
            if (fromRelay)
               mpSendRaw(PacketBuffer, rlen, mpBroadcastAddr());
            long now = (long)time(NULL);
            for (int i = 0; i < 16; i++)
            {
               if (!mpKnown[i].used || !mpKnown[i].relay) continue;
               if (now - mpKnown[i].last > 60) { mpKnown[i].used = false; continue; }
               if (mpKnown[i].addr.sin_addr.s_addr == fromAddr.sin_addr.s_addr
                   && mpKnown[i].addr.sin_port == fromAddr.sin_port) continue;
               mpSendRaw(PacketBuffer, rlen, mpKnown[i].addr);
            }
            PacketBuffer[5] &= ~1;
         }
         memcpy(data, &PacketBuffer[header], plen);
         return plen;
      }
      return 0;
   }

'''
    s2 = re.sub(r'   bool MP_Init\(\).*?(?=   bool LAN_Init\(\))',
                lambda m: new_mp, s, count=1, flags=re.S)
    assert s2 != s, 'MP section not found'
    open(p, 'w').write(s2)
PY
# Orange DS v2.11: voz real de micrófono. El libretro sin parche solo
# genera ruido Blow/White al mantener L2; el núcleo sí acepta PCM real
# en NDS::MicInputFrame (735 muestras/frame ≈ 44.1 kHz). Se agrega un
# anillo SPSC y el símbolo orange_ds_mic_feed que el puente JNI busca
# con dlsym (si falta, Java cae al modo soplido, sin fingir). También
# se exporta el símbolo en link.T. Sin esto no hay voz en el juego.
python3 - <<'PYEOF'
p = 'core/src/libretro/libretro.cpp'; s = open(p).read()
if 'ORANGE_DS_MIC_PCM' not in s:
    ring = """
// ---- Orange DS v2.11: micrófono PCM real (ORANGE_DS_MIC_PCM) ----
// Anillo SPSC: productor = hilo de micrófono de Java vía puente JNI,
// consumidor = retro_run (735 muestras por frame, 44.1 kHz mono).
#define ORANGE_MIC_CAP 32768
static s16 orangeMicRing[ORANGE_MIC_CAP];
static volatile unsigned orangeMicHead = 0; // escribe productor
static volatile unsigned orangeMicTail = 0; // lee consumidor
extern "C" bool orange_ds_mic_feed(const s16* samples, int count)
{
   if (!samples || count <= 0) return false;
   unsigned head = orangeMicHead;
   unsigned tail = orangeMicTail;
   unsigned used = head - tail;
   if (used >= ORANGE_MIC_CAP) return false; // lleno: se descarta lo nuevo
   unsigned room = ORANGE_MIC_CAP - used;
   if ((unsigned)count > room) count = (int)room;
   for (int i = 0; i < count; i++)
      orangeMicRing[(head + i) & (ORANGE_MIC_CAP - 1)] = samples[i];
   orangeMicHead = head + (unsigned)count;
   return true;
}
// Devuelve 735 si copió voz a out (rellena con silencio si el productor
// se detuvo con un resto); 0 si no hay voz que entregar este frame.
static int orangeMicConsume(s16* out)
{
   static unsigned lastHead = 0;
   static int staleFrames = 0;
   unsigned head = orangeMicHead;
   unsigned tail = orangeMicTail;
   unsigned avail = head - tail;
   if (head != lastHead) { lastHead = head; staleFrames = 0; }
   else if (avail > 0) staleFrames++;
   if (avail == 0) return 0;
   if (avail < 735 && staleFrames < 10) return 0; // esperar bloque completo
   unsigned n = avail < 735 ? avail : 735;
   for (unsigned i = 0; i < n; i++)
      out[i] = orangeMicRing[(tail + i) & (ORANGE_MIC_CAP - 1)];
   for (unsigned i = n; i < 735; i++) out[i] = 0;
   orangeMicTail = tail + n;
   return 735;
}
"""
    assert 'static u8 micNoiseType;' in s
    s = s.replace('static u8 micNoiseType;',
                  'static u8 micNoiseType;' + ring, 1)
    old = """   if (input_state.holding_noise_btn)
   {
      if (micNoiseType)
         Mic_FeedNoise();
      else
      {
         s16 tmp[735];
         for (int i = 0; i < 735; i++) tmp[i] = rand() & 0xFFFF;
         NDS::MicInputFrame(tmp, 735);
      }
   }
   else
   {
      NDS::MicInputFrame(NULL, 0);
   }"""
    new = """   {
      // Orange DS v2.11: la voz PCM real manda sobre el ruido generado.
      s16 micPcm[735];
      if (orangeMicConsume(micPcm) > 0)
      {
         NDS::MicInputFrame(micPcm, 735);
      }
      else if (input_state.holding_noise_btn)
      {
         if (micNoiseType)
            Mic_FeedNoise();
         else
         {
            s16 tmp[735];
            for (int i = 0; i < 735; i++) tmp[i] = rand() & 0xFFFF;
            NDS::MicInputFrame(tmp, 735);
         }
      }
      else
      {
         NDS::MicInputFrame(NULL, 0);
      }
   }"""
    assert old in s, 'mic section not found'
    s = s.replace(old, new, 1)
    open(p, 'w').write(s)
p = 'core/src/libretro/link.T'; s = open(p).read()
if 'orange_ds_' not in s:
    s = s.replace('global: retro_*;', 'global: retro_*; orange_ds_*;')
    open(p, 'w').write(s)
PYEOF

# Orange DS v2.17: frameskip REAL en el núcleo (ORANGE_DS_FRAMESKIP).
# Antes el salto solo evitaba copiar el frame en el puente y melonDS
# renderizaba igual las dos pantallas por software: en acción pesada
# bajaba a 24 FPS con "salto auto 2" y el audio se distorsionaba por
# underrun. Ahora, si el puente pone ORANGE_DS_SKIP_RENDER=1, el núcleo
# no dibuja scanlines ni sprites 2D ese frame; con
# ORANGE_DS_SKIP_RENDER_3D=1 tampoco renderiza el 3D que se vería en el
# frame siguiente (Java solo lo activa si ese también se salta).
# Guardas: no se salta si el juego usa display FIFO o captura a VRAM
# (ahí el contenido renderizado sí lo lee el juego). La geometría 3D,
# IRQ, DMA y el resto de la emulación siguen intactos.
python3 - <<'PYEOF'
p = 'core/src/GPU.cpp'; s = open(p).read()
if 'ORANGE_DS_FRAMESKIP' not in s:
    if '#include <cstdlib>' not in s:
        s = s.replace('#include <string.h>', '#include <string.h>\n#include <cstdlib>', 1)
    s = s.replace('bool RunFIFO;',
        'bool RunFIFO;\n// ORANGE_DS_FRAMESKIP: salto real de render 2D este frame.\nstatic bool OrangeSkipRender = false;', 1)
    old = """    RunFIFO = GPU2D_A.UsesFIFO() || NDS::DMAsInMode(0, 0x04);"""
    new = """    RunFIFO = GPU2D_A.UsesFIFO() || NDS::DMAsInMode(0, 0x04);

    // ORANGE_DS_FRAMESKIP: solo si el puente lo pide y el juego no
    // necesita lo renderizado (FIFO de display o captura a VRAM).
    {
        const char* e = getenv("ORANGE_DS_SKIP_RENDER");
        OrangeSkipRender = e && e[0] == '1' && !RunFIFO
            && !(GPU2D_A.CaptureCnt & (1u << 31));
    }"""
    assert old in s; s = s.replace(old, new, 1)
    old = """        if (line < 192)
        {
            GPU2D_Renderer->DrawScanline(line, &GPU2D_A);
            GPU2D_Renderer->DrawScanline(line, &GPU2D_B);
        }

        // sprites are pre-rendered one scanline in advance
        if (line < 191)
        {
            GPU2D_Renderer->DrawSprites(line+1, &GPU2D_A);
            GPU2D_Renderer->DrawSprites(line+1, &GPU2D_B);
        }"""
    new = """        if (!OrangeSkipRender)
        {
            if (line < 192)
            {
                GPU2D_Renderer->DrawScanline(line, &GPU2D_A);
                GPU2D_Renderer->DrawScanline(line, &GPU2D_B);
            }

            // sprites are pre-rendered one scanline in advance
            if (line < 191)
            {
                GPU2D_Renderer->DrawSprites(line+1, &GPU2D_A);
                GPU2D_Renderer->DrawSprites(line+1, &GPU2D_B);
            }
        }"""
    assert old in s; s = s.replace(old, new, 1)
    old = """    else if (VCount == 262)
    {
        GPU2D_Renderer->DrawSprites(0, &GPU2D_A);
        GPU2D_Renderer->DrawSprites(0, &GPU2D_B);
    }"""
    new = """    else if (VCount == 262 && !OrangeSkipRender)
    {
        GPU2D_Renderer->DrawSprites(0, &GPU2D_A);
        GPU2D_Renderer->DrawSprites(0, &GPU2D_B);
    }"""
    assert old in s; s = s.replace(old, new, 1)
    open(p, 'w').write(s)

p = 'core/src/GPU3D.cpp'; s = open(p).read()
if 'ORANGE_DS_FRAMESKIP' not in s:
    if '#include <cstdlib>' not in s:
        s = s.replace('#include <string.h>', '#include <string.h>\n#include <cstdlib>', 1)
    old = """void VCount215()
{
    CurrentRenderer->RenderFrame();
}"""
    new = """void VCount215()
{
    // ORANGE_DS_FRAMESKIP: el 3D renderizado aquí se ve en el frame
    // siguiente; Java solo pide saltarlo si ese también se salta.
    // Con captura a VRAM activa nunca se salta (el 2D espera estas
    // líneas con semáforo y el juego lee lo capturado).
    const char* e = getenv("ORANGE_DS_SKIP_RENDER_3D");
    if (e && e[0] == '1' && !(GPU::GPU2D_A.CaptureCnt & (1u << 31)))
    {
        OrangeRenderSkipped = true;
        return;
    }
    OrangeRenderSkipped = false;
    CurrentRenderer->RenderFrame();
}"""
    assert old in s; s = s.replace(old, new, 1)
    open(p, 'w').write(s)

# Sincronización del renderer 3D por hilos al saltar: VCount144 espera
# Sema_RenderDone del render lanzado en VCount215 del frame anterior;
# si ese render se saltó, esperar colgaría el frame. Y si el 2D se
# saltó pero el 3D sí renderizó, quedan posts de scanline sin consumir
# que harían que GetLine no esperara el render vigente (líneas viejas).
p = 'core/src/GPU3D.h'; s = open(p).read()
if 'OrangeRenderSkipped' not in s:
    s = s.replace('extern bool AbortFrame;',
                  'extern bool AbortFrame;\nextern bool OrangeRenderSkipped; // ORANGE_DS_FRAMESKIP', 1)
    open(p, 'w').write(s)
p = 'core/src/GPU3D.cpp'; s = open(p).read()
if 'bool OrangeRenderSkipped' not in s:  # v2.18: idempotente (antes duplicaba en cada corrida)
    s = s.replace('bool AbortFrame;',
                  'bool AbortFrame;\nbool OrangeRenderSkipped = false; // ORANGE_DS_FRAMESKIP', 1)
    open(p, 'w').write(s)
p = 'core/src/GPU3D_Soft.cpp'; s = open(p).read()
if 'ORANGE_DS_FRAMESKIP' not in s:
    old = """void SoftRenderer::VCount144()
{
    if (RenderThreadRunning.load(std::memory_order_relaxed) && !GPU3D::AbortFrame)
        Platform::Semaphore_Wait(Sema_RenderDone);
}"""
    new = """void SoftRenderer::VCount144()
{
    // ORANGE_DS_FRAMESKIP: si el render anterior se saltó, no hay
    // Sema_RenderDone que esperar.
    if (OrangeRenderSkipped) return;
    if (RenderThreadRunning.load(std::memory_order_relaxed) && !GPU3D::AbortFrame)
        Platform::Semaphore_Wait(Sema_RenderDone);
}"""
    assert old in s; s = s.replace(old, new, 1)
    old = """    if (RenderThreadRunning.load(std::memory_order_relaxed))
    {
        Platform::Semaphore_Post(Sema_RenderStart);
    }"""
    new = """    if (RenderThreadRunning.load(std::memory_order_relaxed))
    {
        // ORANGE_DS_FRAMESKIP: descartar posts de scanline que el 2D
        // saltado no consumió, para que GetLine espere este render.
        Platform::Semaphore_Reset(Sema_ScanlineCount);
        Platform::Semaphore_Post(Sema_RenderStart);
    }"""
    assert old in s; s = s.replace(old, new, 1)
    open(p, 'w').write(s)
PYEOF

# v2.7 universal: 4 arquitecturas en un solo APK (sin splits que
# Brandon tenga que elegir). JIT solo 64 bits; 32 bits intérprete.
ABIS="${ORANGE_DS_ABIS:-arm64-v8a armeabi-v7a x86_64 x86}"
rm -rf "$WORK/apk/lib"
for ABI in $ABIS; do
  # Página de 16 KB: solo 64 bits (los equipos de 16 KB son de 64 bits;
  # alinear también 32 bits solo engordaría el APK sin beneficio).
  PAGEFLAGS=""
  case "$ABI" in
    arm64-v8a|x86_64)
      PAGEFLAGS="-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384" ;;
  esac
  echo "=== Núcleo melonDS $ABI ==="
  # -j2 por defecto: con -j$(nproc) el compilador de teakra puede
  # morir por falta de memoria en máquinas chicas/compartidas
  # (Error 137); en una máquina grande: ORANGE_DS_JOBS=8 ./build.sh

# Orange DS v2.13: cámara DSi con foto del usuario (ORANGE_DS_DSI_CAM).
# RequestFrame del núcleo solo generaba un patrón de prueba (TODO del
# propio melonDS). Si Java dejó files/dsi_camera.rgb565 (256x192
# RGB565 LE, foto elegida por Brandon), se usa como frame; si no,
# patrón de siempre. Sin foto no cambia nada.
python3 - <<'PYEOF'
p = 'core/src/DSi_Camera.cpp'; s = open(p).read()
if 'ORANGE_DS_DSI_CAM' not in s:
    if '#include <cstdio>' not in s:
        s = s.replace('#include "DSi_Camera.h"',
                      '#include "DSi_Camera.h"\n#include <cstdio>', 1)
    old = "    // TODO: picture size, data type, cropping, etc"
    new = """    // ORANGE_DS_DSI_CAM: foto del usuario si existe (256x192 RGB565)
    {
        static long lastCheck = 0;
        static bool havePhoto = false;
        static u8 photo[256*192*2];
        long now = (long)time(nullptr);
        if (now != lastCheck)
        {
            lastCheck = now;
            FILE* f = fopen("/data/data/com.zakponeck.orangeds/files/dsi_camera.rgb565", "rb");
            if (f)
            {
                havePhoto = fread(photo, 1, sizeof(photo), f) == sizeof(photo);
                fclose(f);
            }
            else havePhoto = false;
        }
        if (havePhoto)
        {
            memcpy(FrameBuffer, photo, sizeof(photo));
            return;
        }
    }
    // TODO: picture size, data type, cropping, etc"""
    assert old in s
    s = s.replace(old, new, 1)
    if '#include <cstring>' not in s:
        s = s.replace('#include <cstdio>', '#include <cstdio>\n#include <cstring>\n#include <ctime>', 1)
    open(p, 'w').write(s)
PYEOF

  (cd core && "$ANDROID_NDK_HOME/ndk-build" -j"${ORANGE_DS_JOBS:-2}" APP_ABI="$ABI" \
    APP_PLATFORM=android-26 APP_OPTIM=release APP_LDFLAGS="$PAGEFLAGS")
  mkdir -p "$WORK/apk/lib/$ABI"
  cp "core/libs/$ABI/libretro.so" "$WORK/apk/lib/$ABI/libmelonds.so"
  "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" \
    --strip-unneeded "$WORK/apk/lib/$ABI/libmelonds.so" || true
  case "$ABI" in
    arm64-v8a)   TARGET=aarch64-linux-android26; ARCHFLAGS="-march=armv8-a+simd" ;;
    armeabi-v7a) TARGET=armv7a-linux-androideabi26; ARCHFLAGS="-march=armv7-a -mfpu=neon -mfloat-abi=softfp" ;;
    x86_64)      TARGET=x86_64-linux-android26; ARCHFLAGS="-march=x86-64" ;;
    x86)         TARGET=i686-linux-android26; ARCHFLAGS="-march=i686" ;;
    *) echo "ABI no soportada: $ABI" >&2; exit 1 ;;
  esac
  echo "=== Puente Orange DS $ABI ==="
  "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/clang" \
    --target="$TARGET" -O3 -DNDEBUG -fPIC -shared \
    $ARCHFLAGS $PAGEFLAGS -ffunction-sections -fdata-sections \
    -Wl,--gc-sections \
    -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
    app/src/main/cpp/orange_ds_bridge.c \
    -o "$WORK/apk/lib/$ABI/liborangeds.so" -ldl -llog -ljnigraphics
  "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" \
    --strip-unneeded "$WORK/apk/lib/$ABI/liborangeds.so" || true
done

# 2) Recursos + manifiesto
BT="$ANDROID_HOME/build-tools/35.0.0"
PLATFORM="$ANDROID_HOME/platforms/android-35/android.jar"
"$BT/aapt2" compile --dir app/src/main/res -o "$WORK/res.zip"
"$BT/aapt2" link -o "$WORK/unsigned.apk" -I "$PLATFORM" \
  --manifest app/src/main/AndroidManifest.xml -A app/src/main/assets "$WORK/res.zip" \
  --java "$WORK/gen" --min-sdk-version 26 --target-sdk-version 35

# 3) Java -> dex
mkdir -p "$WORK/classes"
find app/src/main/java "$WORK/gen" -name '*.java' > "$WORK/sources.txt"
# junrar (RAR4/RAR5, UnRAR) + slf4j-api (MIT) + Commons Compress (Apache-2.0)
# XZ for Java (0BSD) y Commons IO (Apache-2.0) para .7z, en app/libs/
LIBS="$ROOT/app/libs/junrar-8.1.2.jar:$ROOT/app/libs/slf4j-api-2.0.17.jar:$ROOT/app/libs/commons-compress-1.27.1.jar:$ROOT/app/libs/xz-1.10.jar:$ROOT/app/libs/commons-io-2.22.0.jar"
javac -encoding UTF-8 -g:none -source 17 -target 17 -cp "$PLATFORM:$LIBS" -d "$WORK/classes" @"$WORK/sources.txt"
"$BT/d8" --lib "$PLATFORM" --min-api 26 --output "$WORK" $(find "$WORK/classes" -name '*.class') "$ROOT/app/libs/junrar-8.1.2.jar" "$ROOT/app/libs/slf4j-api-2.0.17.jar" "$ROOT/app/libs/commons-compress-1.27.1.jar" "$ROOT/app/libs/xz-1.10.jar" "$ROOT/app/libs/commons-io-2.22.0.jar"

# 4) Empaquetar, alinear y firmar
cp "$WORK/unsigned.apk" "$WORK/orange.apk"
cd "$WORK"
zip -q orange.apk classes.dex
zip -q -r orange.apk apk/lib
python3 - <<'PY'
import zipfile, shutil
src = zipfile.ZipFile('orange.apk')
out = zipfile.ZipFile('orange2.apk', 'w', zipfile.ZIP_DEFLATED)
for item in src.infolist():
    data = src.read(item.filename)
    name = item.filename
    if name.startswith('apk/lib/'):
        name = name[len('apk/'):]
    # Librerías y resources.arsc sin comprimir: Android 11+ rechaza
    # instalar APKs con resources.arsc comprimido (targetSdk >= 30).
    compress = zipfile.ZIP_STORED if name.endswith('.so') or name == 'resources.arsc' else zipfile.ZIP_DEFLATED
    out.writestr(zipfile.ZipInfo(name), data, compress_type=compress)
out.close(); src.close()
shutil.move('orange2.apk', 'orange.apk')
PY
cd "$ROOT"
# -P 16: .so sin comprimir alineadas a 16 KB dentro del APK (página
# de 16 KB; -P no se puede combinar con -p). El 4 final es la
# alineación clásica del resto de entradas.
"$BT/zipalign" -f -P 16 4 "$WORK/orange.apk" "$WORK/orange-aligned.apk"
KEYSTORE="${ORANGE_DS_KEYSTORE:-$HOME/workspace/orange-ds-signing/orange-ds.p12}"
if [ -n "${ORANGE_DS_KEYSTORE_PASSWORD:-}" ]; then
  PASS="$ORANGE_DS_KEYSTORE_PASSWORD"
else
  PASS="$(cat "$HOME/workspace/orange-ds-signing/password.txt")"
fi
VERSION="$(grep -o 'android:versionName="[^"]*"' app/src/main/AndroidManifest.xml | cut -d'"' -f2)"
OUT="$ROOT/Orange-DS-v$VERSION.apk"
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-type PKCS12 \
  --ks-pass "pass:$PASS" --key-pass "pass:$PASS" \
  --out "$OUT" "$WORK/orange-aligned.apk"
"$BT/apksigner" verify --print-certs "$OUT" | grep -E "DN:|SHA-256" || true
ls -lh "$OUT"
echo "APK listo: $OUT"
