# Unique chat nicks — design

## Why

Two viewers could chat under the same nick: the server kept no record of who uses which nick.
Nicks should be exclusive while someone is using them. No accounts or passwords.

## Design (approved)

- The server keeps an in-memory registry: which client holds which nick. A client is one
  browser, identified by the random id it already keeps in local storage (the telemetry id),
  sent as `clientId` with each join and send. Tabs and reconnects of one browser share it.
- A client holds the nick it joins or sends with. Nicks compare ignoring case. Choosing a new
  nick releases the old one.
- After a client's last connection closes, its nick stays held for 60 seconds (covers reloads
  and dropped connections), then frees up.
- A request with a nick another client holds gets `{"responseType":"error","code":"nickInUse"}`
  instead of being sent; the connection stays open. The chat clears the nick and shows
  "That nick is in use, choose another." in the nick picker.
- The chat sends its nick when joining (it never did: `this.nick` in `onopen` was the
  socket's), and re-joins when the nick changes, so a clash shows before the first message.
- A client without a valid `clientId` (old cached page, scripts) holds a nick only while its
  connection is open.
- Not changed: admin posts through the API (`/chat/write`, `/chat/cmd`) may use any nick;
  existing nick format rules.

## Approaches considered

- Per browser id (chosen): own tabs and reloads aren't "someone else".
- Per connection: a reload or second tab would be locked out of its own nick.
- Per IP address: blocks people sharing a network, and doesn't stop two browsers.
