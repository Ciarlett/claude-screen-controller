// SPDX-FileCopyrightText: 2026 Ciarlett
// SPDX-License-Identifier: AGPL-3.0-only

// Opens a fixed-address ngrok tunnel to the local server of the app.
// Usage: NGROK_AUTHTOKEN=... fisso http://127.0.0.1:PORT
package main

import (
	"context"
	"fmt"
	"net/url"
	"os"

	"golang.ngrok.com/ngrok"
	"golang.ngrok.com/ngrok/config"
)

func main() {
	if len(os.Args) != 2 {
		os.Exit(2)
	}
	to, err := url.Parse(os.Args[1])
	if err == nil {
		var f ngrok.Forwarder
		f, err = ngrok.ListenAndForward(context.Background(), to, config.HTTPEndpoint(), ngrok.WithAuthtokenFromEnv(),
			ngrok.WithDisconnectHandler(func(_ context.Context, _ ngrok.Session, e error) { fmt.Println("DOWN", e) }),
			ngrok.WithConnectHandler(func(context.Context, ngrok.Session) { fmt.Println("UP") }))
		if err == nil {
			fmt.Println("URL", f.URL())
			err = f.Wait()
		}
	}
	fmt.Println("ERROR", err)
	os.Exit(1)
}
