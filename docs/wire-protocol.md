# Binary wire protocol, by hand

A fee quote on the `fees` remote object (Visa card, R$ 100.00, 3 installments), requestId 7, sent straight to the authorizer's TCP plugin (port 9081):

```bash
{ printf '\x00\x00\x00\x37\x01\x00\x00\x00\x07\x00\x00\x00\x2e\x04\x66\x65\x65\x73\x05\x71\x75\x6f\x74\x65\x00\x00\x10\x34\x31\x31\x31\x31\x31\x31\x31\x31\x31\x31\x31\x31\x31\x31\x31\x00\x00\x00\x00\x00\x00\x27\x10\x00\x00\x00\x00\x00\x00\x00\x03'; sleep 1; } \
  | nc -w 2 127.0.0.1 9081 | xxd -p
# 0000001a0200000007000000110100000000000001900000000000002580
```

## Request

| # | Field | Type | Hex |
|---|---|---|---|
| 0 | frame length (55) | i32 | `00000037` |
| 1 | `type` (REQUEST) | u8 | `01` |
| 2 | `requestId` | i32 | `00000007` |
| 3 | `payloadLength` (46) | i32 | `0000002e` |
| 4 | `objectId` "fees" | str8 | `04 66656573` |
| 5 | `operation` "quote" | str8 | `05 71756f7465` |
| 6 | `encoding` (BINARY) | u8 | `00` |
| 7 | context entries | u8 | `00` |
| 8 | `cardNumber` | str8 | `10 34313131...31` |
| 9 | `amount` (10000) | i64 | `0000000000002710` |
| 10 | `installments` (3) | i64 | `0000000000000003` |

Fields 8 to 10 follow the parameter order of `FeeController.quote`.

## Response

| Field | Hex | Value |
|---|---|---|
| frame length | `0000001a` | 26 |
| `type` | `02` | RESPONSE |
| `requestId` | `00000007` | 7 |
| `payloadLength` | `00000011` | 17 |
| `brand` (ordinal) | `01` | VISA |
| `feeAmount` | `0000000000000190` | 400 |
| `liquidAmount` | `0000000000002580` | 9600 |

Field 0 is the framing of `Connection` (Single-Socket Channel): an `i32` with the message length, sent before every message in both directions.
