//go:build windows

package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"os"

	"github.com/xtls/xray-core/core"
	_ "github.com/xtls/xray-core/main/distro/all"
)

func newCore(profile []byte) (tunnelCore, error) {
	config, err := core.LoadConfig("json", bytes.NewReader(profile))
	if err != nil {
		return nil, err
	}
	instance, err := core.New(config)
	if err != nil {
		return nil, err
	}
	// SSH, WireGuard and stand-alone runtime tests keep the original lifecycle.
	var spec struct{ Outbounds []struct{ Protocol string } }
	if len(config.Outbound) > 0 && config.Outbound[0].Tag == "vpn" &&
		json.Unmarshal(profile, &spec) == nil && len(spec.Outbounds) != 0 {
		switch spec.Outbounds[0].Protocol {
		case "vless", "vmess", "trojan", "shadowsocks":
			return attachRoute(instance)
		}
	}
	return instance, nil
}

func main() {
	// No elevation or registry changes here; the app/service must own that boundary.
	// Never print raw core errors, which can include server and profile details.
	if err := ownTunnel(os.Stdin, os.Stdout, newCore); err != nil {
		fmt.Fprintln(os.Stderr, err.Error())
		os.Exit(1)
	}
}
