package com.sgmwstarlight.starrange;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** One shell command over the plain adb wire protocol. No Android dependency. */
final class AdbShell {
    static final int CNXN = 0x4e584e43, OPEN = 0x4e45504f, OKAY = 0x59414b4f, CLSE = 0x45534c43,
            WRTE = 0x45545257, AUTH = 0x48545541;
    private static final int MAX_DATA = 1 << 20;

    static final class Packet {
        int command, arg0, arg1;
        byte[] data;
    }

    private AdbShell() {}

    /** Abstract socket names in adbd's comma separated listen setting. */
    static java.util.List<String> localNames(String setting) {
        java.util.List<String> names = new java.util.ArrayList<>();
        for (String part : setting.split(",")) {
            String address = part.trim();
            if (address.startsWith("localabstract:") && address.length() > 14) names.add(address.substring(14));
        }
        return names;
    }

    /** Returns the command's output. Throws when adbd refuses or the connection ends early. */
    static String run(InputStream input, OutputStream out, String command) throws IOException {
        DataInputStream in = new DataInputStream(input);
        send(out, CNXN, 0x01000000, 4096, "host::\0".getBytes(StandardCharsets.UTF_8));
        Packet p = read(in);
        if (p.command == AUTH) throw new IOException("车机的调试服务需要授权密钥");
        if (p.command != CNXN) throw new IOException("车机的调试服务没有正确应答");
        send(out, OPEN, 1, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        boolean opened = false;
        while (true) {
            p = read(in);
            if (p.command == OKAY) opened = true;
            else if (p.command == WRTE) {
                text.write(p.data);
                if (text.size() > MAX_DATA) throw new IOException("车机的调试服务返回内容过长");
                send(out, OKAY, 1, p.arg0, new byte[0]);
            } else if (p.command == CLSE) {
                if (!opened) throw new IOException("车机的调试服务拒绝执行命令");
                return text.toString("UTF-8").trim();
            }
        }
    }

    static void send(OutputStream out, int command, int arg0, int arg1, byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        int sum = 0;
        for (byte x : data) sum += x & 0xff;
        b.putInt(command).putInt(arg0).putInt(arg1).putInt(data.length).putInt(sum).putInt(~command).put(data);
        out.write(b.array());
        out.flush();
    }

    static Packet read(DataInputStream in) throws IOException {
        byte[] head = new byte[24];
        in.readFully(head);
        ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        Packet p = new Packet();
        p.command = b.getInt(); p.arg0 = b.getInt(); p.arg1 = b.getInt();
        int length = b.getInt();
        b.getInt();
        if (b.getInt() != ~p.command || length < 0 || length > MAX_DATA) throw new IOException("车机的调试服务数据异常");
        p.data = new byte[length];
        in.readFully(p.data);
        return p;
    }
}
