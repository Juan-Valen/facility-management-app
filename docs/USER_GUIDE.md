# WeClean user guide

How to use the app, screen by screen. Things only managers can do are marked **Manager**.

## Signing in and roles

Sign in with your work account (email and password, with a one-time code when asked). Your role is set by
a manager and decides what you see:

| | Worker (cleaner) | Supervisor and Manager |
|---|---|---|
| Shifts | See shifts | Also plan and delete shifts |
| Supplies | Take supplies; orders wait for approval | Orders go through at once; approve or reject workers' orders; add products; suggested order and deliveries |
| Keys | Check out, return, verify | Also register NFC tags on key sets |
| Checklists | Tick tasks, add photo proof, undo your own ticks | Also add and remove tasks, undo anyone's tick |
| Dashboard | – | Yes |

The server checks every action, so a role can't do more than this even with an old version of the app.

## The main screen

Five tabs at the bottom: **Areas, Supplies, Keys, Shifts, Chats**. The header has:

- **Refresh** – reloads the current screen from the server.
- **Cart** – shown on Supplies when the cart has items.
- **Dashboard** (chart icon) – **Manager**.
- **Settings** – account, theme, server status.

A red dot on a tab means something needs attention, such as an overdue key set.

## Areas

<img src="screenshots/areas.png" width="220" align="right" alt="Areas">

The top tiles count active zones, chemicals and key sets that are out. Below them is one card per work
area:

- **Assigned chemical inventory** – the products kept in that area.
- **Secured key rings** – the key sets of the area, with **NFC Check** to verify a ring by scanning it.
- **Log Custodial Audit** – records that you inspected the area now.
- **Checklist** – today's tasks for the area.

### Checklist

Tap a task to tick it; tap again to untick it. You can undo your own ticks; a manager can undo anyone's.
The camera button adds a **photo proof** to a task; the picture button shows the photo already attached.
**Manager:** type a task under the list and tap **Add**, or remove a task with the bin icon (past records
stay).

<br clear="right">

## Supplies

<img src="screenshots/supplies.png" width="220" align="right" alt="Supplies">

- Search by name, product ID or barcode, or tap the **barcode icon** to scan with the camera.
- The filter button shows only products in stock, low or out of stock.
- **Add to Cart**, then open the cart from the header and tap **Place Order**. Stock is taken out when
  the order is placed.
- **Workers:** the order shows *Waiting for approval* until a manager approves it. If it's rejected, the
  stock is returned.
- **Manager:** *Waiting for your approval* lists workers' orders with **Approve** and **Reject**.
- **Manager:** a scanned barcode that isn't in WeClean can be added as a new product.

### Low stock and suggested order (Manager)

When products fall below their minimum, a *N product(s) low on stock* card appears. It opens the
**Suggested order**, which proposes quantities that refill each product to twice its minimum. Adjust the
quantities and order from your supplier. When the delivery arrives, tap **Mark delivery received** to add
it to stock. **Change minimum** sets when a product counts as low.

<br clear="right">

## Keys and NFC

<img src="screenshots/keys.png" width="220" align="right" alt="Keys">

Every key set has an NFC sticker. On the **Keys** tab:

- **Tap to NFC Scan** opens the scanner (below).
- Each key set shows whether it is available, checked out (and by whom, since when) or **overdue**.
- **Check out** / **Return key** work without scanning too.
- **History** lists who had the set, when they took and returned it, and whether it came back late.
- Filters: all, available, checked out, overdue.

A key set is **overdue** when the holder's shift that day has ended, or 12 hours after check-out without a
shift. The holder and the managers get a notification.

### NFC key scan

<img src="screenshots/nfc.png" width="220" align="right" alt="NFC key scan">

**Scan key:** tap **Start scan** and hold the top of the phone against the key ring's sticker. The app
shows the key set; from there **Check out**, **Return** or **Verify** (checks the tag belongs to that set).

**Register tag (Manager):** pick a key set, then scan the new sticker to attach it.

**No NFC?** Type the UID printed on the sticker (e.g. `04A23B1C5D6E80`) and tap **Look up**.

On iPhone, reading NFC tags needs the app to be signed with a paid Apple developer account; until then use
the typed UID (see [Deployment](../backlog/DEPLOYMENT.md)).

<br clear="right">

## Shifts

<img src="screenshots/shifts.png" width="220" align="right" alt="Shifts">

- The week strip shows a dot on days with shifts; tap a day to see its shifts. **Full month** opens the
  calendar.
- Each shift shows the title, the employee, a type (Normal, Training, Hazardous) and, when expanded, the
  time, area and notes.
- Search finds shifts in the shown week.
- **Manager:** **Plan shift** creates one for the selected day (employee, times, optional area and notes);
  expanded shifts can be deleted.

You get a notification 30 minutes before your shift starts.

<br clear="right">

## Chats

- The list shows your conversations, newest first, with unread counts. Filter by unread or by role.
- Search finds both existing chats and people you haven't written to yet; **+** starts a new chat.
- In a chat: send text or a photo (camera or gallery). Long-press a message to **reply**, **copy** or
  **delete** it (deleted for everyone). Quick answers above the keyboard send common replies with one tap.
- Ticks show *sent*, *delivered* and *read*. A message that couldn't be sent shows *Not sent*; tap it to
  retry.

## Dashboard (Manager)

<img src="screenshots/dashboard.png" width="220" align="right" alt="Dashboard">

Today's tasks done, keys out (and overdue), products low on stock and orders to approve. Then the last 7
days: checklist tasks done, supplies taken and delivered, the most used products and the lowest stock.
**Tables** switches every chart to a table.

<br clear="right">

## Notifications

| When | Who |
|---|---|
| A shift starts in 30 minutes | The employee |
| A key set is overdue | The holder and managers |
| A worker places an order | Managers |
| An order is approved or rejected | The worker who placed it |
| A product falls below its minimum | Managers |
| A new chat message arrives | The other person in the chat (not while that chat is open) |

While the app is open it checks for new notifications every 30 seconds. Push notifications while the app
is closed need Firebase to be set up (see [Deployment](../backlog/DEPLOYMENT.md)).

## Working offline

When the server can't be reached, a banner says you are offline. You can still:

- see the last loaded data,
- change the cart and place orders (shown as *Waiting to sync*),
- check out and return key sets,
- tick and untick checklist tasks.

These changes are sent in order as soon as the connection is back. If the server refuses one, for example
because someone else already took the key set, the app tells you. Planning shifts, approving orders, chat,
photos and NFC tag registration need a connection.

## Settings

- **Account** – who is signed in, and **Sign out**.
- **Theme** – follow the phone, light or dark.
- **Server** – whether the server can be reached.
- **Developer options** (test builds only) – server address for a real phone on the same Wi-Fi, and
  **Demo data** to try the app without a server.

The app follows the phone's language: Finnish when the phone is set to Finnish, otherwise English.
