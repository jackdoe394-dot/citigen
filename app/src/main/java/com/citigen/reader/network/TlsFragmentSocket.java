package com.citigen.reader.network;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.SocketException;
import java.nio.channels.SocketChannel;

public final class TlsFragmentSocket extends Socket {
    private final Socket inner;
    private final OutputStream fragmentingOut;

    public TlsFragmentSocket(Socket inner) throws IOException {
        this.inner = inner;
        this.fragmentingOut = new FragmentingOutputStream(inner.getOutputStream());
    }

    @Override public InputStream getInputStream() throws IOException { return inner.getInputStream(); }
    @Override public OutputStream getOutputStream() { return fragmentingOut; }
    @Override public synchronized void close() throws IOException { inner.close(); }
    @Override public void connect(SocketAddress endpoint) throws IOException { inner.connect(endpoint); }
    @Override public void connect(SocketAddress endpoint, int timeout) throws IOException { inner.connect(endpoint, timeout); }
    @Override public void bind(SocketAddress bindpoint) throws IOException { inner.bind(bindpoint); }
    @Override public InetAddress getInetAddress() { return inner.getInetAddress(); }
    @Override public InetAddress getLocalAddress() { return inner.getLocalAddress(); }
    @Override public int getPort() { return inner.getPort(); }
    @Override public int getLocalPort() { return inner.getLocalPort(); }
    @Override public SocketAddress getRemoteSocketAddress() { return inner.getRemoteSocketAddress(); }
    @Override public SocketAddress getLocalSocketAddress() { return inner.getLocalSocketAddress(); }
    @Override public SocketChannel getChannel() { return inner.getChannel(); }
    @Override public void setTcpNoDelay(boolean on) throws SocketException { inner.setTcpNoDelay(on); }
    @Override public boolean getTcpNoDelay() throws SocketException { return inner.getTcpNoDelay(); }
    @Override public void setSoLinger(boolean on, int linger) throws SocketException { inner.setSoLinger(on, linger); }
    @Override public int getSoLinger() throws SocketException { return inner.getSoLinger(); }
    @Override public void sendUrgentData(int data) throws IOException { inner.sendUrgentData(data); }
    @Override public void setOOBInline(boolean on) throws SocketException { inner.setOOBInline(on); }
    @Override public boolean getOOBInline() throws SocketException { return inner.getOOBInline(); }
    @Override public synchronized void setSoTimeout(int timeout) throws SocketException { inner.setSoTimeout(timeout); }
    @Override public synchronized int getSoTimeout() throws SocketException { return inner.getSoTimeout(); }
    @Override public synchronized void setSendBufferSize(int size) throws SocketException { inner.setSendBufferSize(size); }
    @Override public synchronized int getSendBufferSize() throws SocketException { return inner.getSendBufferSize(); }
    @Override public synchronized void setReceiveBufferSize(int size) throws SocketException { inner.setReceiveBufferSize(size); }
    @Override public synchronized int getReceiveBufferSize() throws SocketException { return inner.getReceiveBufferSize(); }
    @Override public void setKeepAlive(boolean on) throws SocketException { inner.setKeepAlive(on); }
    @Override public boolean getKeepAlive() throws SocketException { return inner.getKeepAlive(); }
    @Override public void setTrafficClass(int tc) throws SocketException { inner.setTrafficClass(tc); }
    @Override public int getTrafficClass() throws SocketException { return inner.getTrafficClass(); }
    @Override public void setReuseAddress(boolean on) throws SocketException { inner.setReuseAddress(on); }
    @Override public boolean getReuseAddress() throws SocketException { return inner.getReuseAddress(); }
    @Override public void shutdownInput() throws IOException { inner.shutdownInput(); }
    @Override public void shutdownOutput() throws IOException { inner.shutdownOutput(); }
    @Override public boolean isConnected() { return inner.isConnected(); }
    @Override public boolean isBound() { return inner.isBound(); }
    @Override public boolean isClosed() { return inner.isClosed(); }
    @Override public boolean isInputShutdown() { return inner.isInputShutdown(); }
    @Override public boolean isOutputShutdown() { return inner.isOutputShutdown(); }
    @Override public void setPerformancePreferences(int connectionTime, int latency, int bandwidth) {
        inner.setPerformancePreferences(connectionTime, latency, bandwidth);
    }
    @Override public String toString() { return inner.toString(); }

    private static final class FragmentingOutputStream extends FilterOutputStream {
        private boolean fragmentedClientHello = false;

        FragmentingOutputStream(OutputStream out) {
            super(out);
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            if (!fragmentedClientHello && len > 8 && (b[off] & 0xFF) == 0x16) {
                fragmentedClientHello = true;
                int[] cuts = new int[]{1, 2, 4, 8, 16};
                int pos = off;
                int end = off + len;
                for (int chunkSize : cuts) {
                    if (pos >= end) break;
                    int step = Math.min(chunkSize, end - pos);
                    out.write(b, pos, step);
                    out.flush();
                    pos += step;
                }
                if (pos < end) {
                    out.write(b, pos, end - pos);
                    out.flush();
                }
                return;
            }
            out.write(b, off, len);
        }
    }
}
