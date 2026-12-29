package ppitch;

/**
 * A two-way link that carries one line of text at a time to exactly one other phone.
 *
 * Two transports implement it: {@link RelayLink} (through the relay server, works between
 * any two phones anywhere) and {@link LanLink} (direct over the local network, no server).
 * Everything above this interface — the online session, the protocol, the game — does not
 * know or care which one it is talking through.
 */
public interface NetLink {

    interface Listener {
        /** The transport is connected and both sides may start talking. */
        void onOpen();

        /** One complete message line from the peer, without the trailing newline. */
        void onMessage(String line);

        /** The link is gone. reason is already user-facing Arabic. */
        void onClose(String reason);
    }

    /** Connects in the background; the listener is called on a network thread. */
    void open(Listener l);

    /** Sends one line to the peer. Safe to call from any thread. */
    void send(String line);

    /** Closes the link and releases its socket. Safe to call more than once. */
    void close();

    boolean isOpen();

    /** True when this transport can take the same seat again after a drop. */
    boolean canResume();

    /** Another attempt on the same seat, in the background. */
    void reconnect();
}
