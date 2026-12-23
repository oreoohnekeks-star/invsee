package de.invzaehler;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Kleine Webseite, die nur auf deinem eigenen PC erreichbar ist. */
public class Dashboard {
    public record Item(String name, int count, int durability, String enchants, boolean armor) {}

    private record Entry(int totems, int crystals, List<Item> items, long time) {}

    private final Map<String, Entry> players = new LinkedHashMap<>();
    private final int port;

    public Dashboard(int port) {
        this.port = port;
    }

    public synchronized void update(String name, int totems, int crystals, List<Item> items) {
        if (!name.matches("[A-Za-z0-9_.*]{1,32}")) return;
        players.put(name, new Entry(totems, crystals, List.copyOf(items), System.currentTimeMillis()));
    }

    private synchronized String json() {
        StringBuilder out = new StringBuilder("[");
        long now = System.currentTimeMillis();
        for (var e : players.entrySet()) {
            if (out.length() > 1) out.append(',');
            Entry v = e.getValue();
            out.append("{\"name\":\"").append(e.getKey())
               .append("\",\"totems\":").append(v.totems())
               .append(",\"crystals\":").append(v.crystals())
               .append(",\"age\":").append((now - v.time()) / 1000)
               .append(",\"items\":[");
            boolean first = true;
            for (Item i : v.items()) {
                if (!first) out.append(',');
                first = false;
                out.append("{\"name\":").append(quote(i.name()))
                   .append(",\"count\":").append(i.count())
                   .append(",\"durability\":").append(i.durability())
                   .append(",\"enchants\":").append(quote(i.enchants()))
                   .append(",\"armor\":").append(i.armor()).append('}');
            }
            out.append("]}");
        }
        return out.append(']').toString();
    }

    private static String quote(String text) {
        StringBuilder q = new StringBuilder("\"");
        for (char c : text.toCharArray()) {
            if (c == '"' || c == '\\') q.append('\\').append(c);
            else if (c < 32) q.append(' ');
            else q.append(c);
        }
        return q.append('"').toString();
    }

    private synchronized void clear() {
        players.clear();
    }

    public void start() {
        Thread thread = new Thread(() -> {
            try (ServerSocket server = new ServerSocket(port, 20, InetAddress.getByName("127.0.0.1"))) {
                while (true) {
                    try (Socket socket = server.accept()) {
                        handle(socket);
                    } catch (IOException ignored) {
                        // Browser hat die Verbindung abgebrochen
                    }
                }
            } catch (IOException e) {
                System.err.println("[InvZaehler] Port " + port + " nicht verfuegbar: " + e.getMessage());
            }
        }, "invzaehler-web");
        thread.setDaemon(true);
        thread.start();
    }

    private void handle(Socket socket) throws IOException {
        socket.setSoTimeout(2000);
        var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
        String request = in.readLine();
        if (request == null) return;
        String line;
        while ((line = in.readLine()) != null && !line.isEmpty()) { /* Header ueberspringen */ }

        String type = "text/html";
        String body = PAGE;
        if (request.startsWith("GET /data ")) {
            type = "application/json";
            body = json();
        } else if (request.startsWith("GET /clear ")) {
            clear();
            body = "ok";
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        OutputStream out = socket.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + type + "; charset=utf-8\r\nCache-Control: no-store\r\n"
                + "Content-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private static final String PAGE = """
        <!doctype html><html lang="de"><meta charset="utf-8"><title>InvZähler</title>
        <style>
          body{margin:0;padding:20px;background:#111;color:#fff;font-family:sans-serif}
          #list{display:flex;flex-wrap:wrap;gap:20px}
          .card{flex:1;min-width:420px;background:#1e1e1e;border-radius:16px;padding:20px;text-align:center}
          .name{font-size:40px;font-weight:bold}
          .row{display:flex;justify-content:space-around}
          .num{font-size:min(14vw,180px);font-weight:bold;line-height:1.1}
          .t{color:#ffd23f}.c{color:#ff6ad5}
          h3{margin:18px 0 8px;text-align:left}
          .armor,.inv{display:grid;gap:6px;text-align:left}
          .armor{grid-template-columns:repeat(auto-fill,minmax(200px,1fr))}
          .inv{grid-template-columns:repeat(auto-fill,minmax(130px,1fr))}
          .item{background:#2c2c2c;border-radius:8px;padding:8px;font-size:15px}
          .small{color:#aaa;font-size:13px}
          .age{font-size:28px;color:#9c9}.old{color:#f66}
        </style>
        <button onclick="fetch('/clear')">Liste leeren</button>
        <p id="info"></p><div id="list"></div>
        <script>
        // Itemnamen koennen von Spielern stammen, deshalb immer escapen.
        const esc = t => String(t).replace(/[&<>"']/g, c => '&#' + c.charCodeAt(0) + ';');
        const box = i => `<div class="item"><b>${i.count>1 ? i.count+'x ' : ''}${esc(i.name)}</b>
          <div class="small">${i.durability>=0 ? 'Haltbarkeit '+i.durability+' %' : ''}</div>
          <div class="small">${esc(i.enchants)}</div></div>`;
        async function load(){
          try{
            const data = await (await fetch('/data')).json();
            document.getElementById('info').textContent = data.length ? '' : 'Gib im Spiel /invsee Name ein.';
            document.getElementById('list').innerHTML = data.map(p =>
              `<div class="card"><div class="name">${p.name}</div><div class="row">
               <div><div class="num t">${p.totems}</div>Totems</div>
               <div><div class="num c">${p.crystals}</div>Crystals</div></div>
               <div class="age ${p.age>30?'old':''}">Stand: vor ${p.age} s</div>
               <h3>Rüstung</h3><div class="armor">${p.items.filter(i=>i.armor).map(box).join('')}</div>
               <h3>Restliches Inventar</h3><div class="inv">${p.items.filter(i=>!i.armor).map(box).join('')}</div></div>`).join('');
          }catch(e){ document.getElementById('info').textContent = 'Keine Verbindung zu Minecraft.'; }
        }
        load(); setInterval(load, 1000);
        </script></html>
        """;
}
