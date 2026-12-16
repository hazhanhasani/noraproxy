// Wire-compatible subset of schwabe/ics-openvpn remoteExample, Apache-2.0.
// Transaction offsets must match the published interface, including omitted methods.
package de.blinkt.openvpn.api;

import android.content.Intent;
import de.blinkt.openvpn.api.IOpenVPNStatusCallback;

interface IOpenVPNAPIService {
    void startVPN(in String inlineconfig) = 3;
    Intent prepare(in String packagename) = 4;
    Intent prepareVPNService() = 5;
    void disconnect() = 6;
    void registerStatusCallback(in IOpenVPNStatusCallback cb) = 9;
    void unregisterStatusCallback(in IOpenVPNStatusCallback cb) = 10;
}
