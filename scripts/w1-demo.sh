#!/usr/bin/env bash
# 【修改为】W5-A：原脚本只覆盖 W1，且依赖本机 mysql 客户端绝对路径 + 固定 sleep。
# 【修改为】W5-B：所有业务请求先登录，下单改为商品计价，支付走回调。
# 覆盖：鉴权、未支付取消、券抵扣/释放、支付+接单+完成、重复回调、已取消后支付退款、
#       用户取消、预约提醒、券过期、管理接口。
set -euo pipefail

API="${API:-http://127.0.0.1:8081}"
# 【修改为】Tier A：商家身份用配置的 userId 做最小校验；发券需要管理端 token。
MERCHANT_USER_ID="${MERCHANT_USER_ID:-1001}"
ADMIN_TOKEN="${ADMIN_TOKEN:-demo-admin}"

# 自动探测 python，不写死路径（WSL 与 Git Bash 通用）
if [ -z "${PY:-}" ]; then
  for c in python python3; do
    if command -v "$c" >/dev/null 2>&1; then PY="$c"; break; fi
  done
fi
[ -n "${PY:-}" ] || { echo "找不到 python；请安装 Python，或设置 PY=python3" >&2; exit 1; }

json_field() {
  "$PY" -c "import sys,json; d=json.load(sys.stdin); print(d.get('$1','') if isinstance(d,dict) else '')"
}

json_first() {
  "$PY" -c "import sys,json; d=json.load(sys.stdin); print(d[0]['$1'] if d else '')"
}

task_status() {
  local biz_type=$1 biz_key=$2
  curl -s "$API/api/admin/tasks?bizType=$biz_type" | "$PY" -c "
import sys, json
key = '$biz_key'
for t in json.load(sys.stdin):
    if str(t.get('bizKey')) == key:
        print(t.get('status')); break
"
}

wait_value() { # url field expected timeout
  local url=$1 field=$2 expected=$3 timeout=${4:-30} v=""
  for _ in $(seq 1 "$timeout"); do
    v=$(curl -s -H "Authorization: Bearer $TOKEN" "$url" | json_field "$field")
    [ "$v" = "$expected" ] && return 0
    sleep 1
  done
  echo "expected $field=$expected, got '$v' ($url)" >&2
  return 1
}

wait_task() { # biz_type biz_key timeout
  local biz_type=$1 biz_key=$2 timeout=${3:-30} v=""
  for _ in $(seq 1 "$timeout"); do
    v=$(task_status "$biz_type" "$biz_key")
    [ "$v" = "SUCCESS" ] && return 0
    sleep 1
  done
  echo "task $biz_type/$biz_key not SUCCESS (last='$v')" >&2
  return 1
}

api() { curl -s -H "Authorization: Bearer $TOKEN" "$@"; }
merchant_api() { curl -s -H "Authorization: Bearer $MERCHANT_TOKEN" "$@"; }
pass() { echo "PASS: $1"; }
fail() { echo "FAIL: $1"; exit 1; }

amount_eq() { # json expected
  echo "$1" | "$PY" -c "import sys,json; a=float(json.load(sys.stdin)['amount']); print('yes' if abs(a-float('$2'))<0.001 else 'no')"
}

sign() { # orderId payNo amount
  # 【修改为】Tier A：金额按“分”纳入签名；原签名只有 orderId:payNo:secret。
  # demo-secret 是演示用共享密钥，需与后端 PaySign.SECRET 保持一致。
  "$PY" -c "import hashlib; cents=round(float('$3')*100); print(hashlib.md5(('$1:$2:%d:demo-secret' % cents).encode()).hexdigest())"
}

notify_pay() { # orderId payNo amount success
  curl -s -X POST "$API/api/pay/notify" -H "Content-Type: application/json" \
    -d "{\"orderId\":$1,\"payNo\":\"$2\",\"amount\":$3,\"sign\":\"$(sign "$1" "$2" "$3")\",\"success\":$4}" >/dev/null
}

issue_coupon() { # body
  # 【修改为】Tier A：发券现在要求管理端 token；原接口任意登录用户都能自领。
  api -X POST "$API/api/coupons" -H "Content-Type: application/json" \
    -H "X-Admin-Token: $ADMIN_TOKEN" -d "$1"
}

echo "== 0. 登录与鉴权 =="
TOKEN=$(curl -s -X POST "$API/api/auth/login" -H "Content-Type: application/json" \
  -d '{"userId":1}' | json_field token)
[ -n "$TOKEN" ] || fail "login"
# 【修改为】Tier A：商家用配置的 userId 登录，接单时必须用这个 token。
MERCHANT_TOKEN=$(curl -s -X POST "$API/api/auth/login" -H "Content-Type: application/json" \
  -d "{\"userId\":$MERCHANT_USER_ID}" | json_field token)
[ -n "$MERCHANT_TOKEN" ] || fail "merchant login"
CODE=$(curl -s -o /dev/null -w "%{http_code}" "$API/api/orders/1")
[ "$CODE" = "401" ] || fail "expected 401 without token, got $CODE"
pass "login ok, anonymous request 401, merchant token ok"

PRODUCT_ID=$(api "$API/api/products?shopId=1" | json_first id)
PRODUCT_PRICE=$(api "$API/api/products?shopId=1" | json_first price)
[ -n "$PRODUCT_ID" ] || fail "no product"
pass "product $PRODUCT_ID price $PRODUCT_PRICE"

echo "== 1. 服务端计价 + 未支付自动取消 =="
ORDER_JSON=$(api -X POST "$API/api/orders" -H "Content-Type: application/json" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":2}]}")
ORDER_ID=$(echo "$ORDER_JSON" | json_field id)
[ "$(amount_eq "$ORDER_JSON" "$("$PY" -c "print(float('$PRODUCT_PRICE')*2)")")" = "yes" ] \
  || fail "amount not server-calculated: $ORDER_JSON"
wait_value "$API/api/orders/$ORDER_ID" status CANCELED 30 || fail "order $ORDER_ID not canceled"
wait_task ORDER_PAY_TIMEOUT "$ORDER_ID" 10 || fail "pay-timeout task"
pass "order $ORDER_ID amount ok, canceled, task SUCCESS"

echo "== 1b. 下单幂等 =="
IDEM_KEY="demo-$(date +%s)-$RANDOM"
ORDER_A=$(api -X POST "$API/api/orders" -H "Content-Type: application/json" \
  -H "Idempotency-Key: $IDEM_KEY" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}")
ORDER_B=$(api -X POST "$API/api/orders" -H "Content-Type: application/json" \
  -H "Idempotency-Key: $IDEM_KEY" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}")
[ "$(echo "$ORDER_A" | json_field id)" = "$(echo "$ORDER_B" | json_field id)" ] \
  || fail "idempotency key created two orders: $ORDER_A / $ORDER_B"
pass "same Idempotency-Key returns same order"

echo "== 1c. 并发幂等 =="
# 【修改为】Tier A：两个请求同时撞同一个 key，验证唯一索引冲突分支；
# 普通 SELECT 在 REPEATABLE READ 下会读旧快照，必须靠 FOR UPDATE 当前读回查。
IDEM_KEY2="concurrent-$(date +%s)-$RANDOM"
A_FILE=$(mktemp); B_FILE=$(mktemp)
api -X POST "$API/api/orders" -H "Content-Type: application/json" -H "Idempotency-Key: $IDEM_KEY2" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}" > "$A_FILE" &
api -X POST "$API/api/orders" -H "Content-Type: application/json" -H "Idempotency-Key: $IDEM_KEY2" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}" > "$B_FILE" &
wait
A_JSON=$(cat "$A_FILE"); B_JSON=$(cat "$B_FILE"); rm -f "$A_FILE" "$B_FILE"
ID_A=$(echo "$A_JSON" | grep -o '"id":[0-9]*' | head -1)
ID_B=$(echo "$B_JSON" | grep -o '"id":[0-9]*' | head -1)
[ -n "$ID_A" ] && [ "$ID_A" = "$ID_B" ] \
  || fail "concurrent idempotency failed: $A_JSON / $B_JSON"
pass "concurrent same Idempotency-Key returns same order"

echo "== 2. 券抵扣 + 超时释放 =="
# 【修改为】Tier A：不带管理端 token 发券必须被拒。
CODE=$(api -X POST "$API/api/coupons" -H "Content-Type: application/json" \
  -d '{"expireInSeconds":60,"discount":10}' -o /dev/null -w "%{http_code}")
[ "$CODE" = "400" ] || fail "coupon issue without admin token should be 400, got $CODE"
COUPON_JSON=$(issue_coupon '{"expireInSeconds":60,"discount":10}')
COUPON_ID=$(echo "$COUPON_JSON" | json_field id)
ORDER2_JSON=$(api -X POST "$API/api/orders" -H "Content-Type: application/json" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}],\"couponId\":$COUPON_ID}")
ORDER2_ID=$(echo "$ORDER2_JSON" | json_field id)
[ "$(amount_eq "$ORDER2_JSON" "$("$PY" -c "print(float('$PRODUCT_PRICE')-10)")")" = "yes" ] \
  || fail "coupon not applied: $ORDER2_JSON"
wait_value "$API/api/coupons/$COUPON_ID" status LOCKED 5 || fail "coupon not locked"
wait_value "$API/api/orders/$ORDER2_ID" status CANCELED 30 || fail "order2 not canceled"
wait_value "$API/api/coupons/$COUPON_ID" status UNUSED 10 || fail "coupon not released"
pass "coupon $COUPON_ID discounted and released"

echo "== 3. 支付回调 + 接单 + 完成 =="
ORDER3_JSON=$(api -X POST "$API/api/orders" -H "Content-Type: application/json" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}")
ORDER3_ID=$(echo "$ORDER3_JSON" | json_field id)
PAY_JSON=$(api -X POST "$API/api/orders/$ORDER3_ID/pay")
PAY_NO=$(echo "$PAY_JSON" | json_field payNo)
[ -n "$PAY_NO" ] || fail "pay not initiated: $PAY_JSON"
wait_value "$API/api/orders/$ORDER3_ID" status PAYING 5 || fail "order3 not PAYING"
ORDER3_AMOUNT=$(api "$API/api/orders/$ORDER3_ID" | json_field amount)
notify_pay "$ORDER3_ID" "$PAY_NO" "$ORDER3_AMOUNT" true
wait_value "$API/api/orders/$ORDER3_ID" status PAID 10 || fail "order3 not PAID"
notify_pay "$ORDER3_ID" "$PAY_NO" "$ORDER3_AMOUNT" true
# 【修改为】Tier A：普通用户接单必须被拒，商家 token 才能接。
CODE=$(api -X POST "$API/api/orders/$ORDER3_ID/accept" -o /dev/null -w "%{http_code}")
[ "$CODE" = "400" ] || fail "normal user accept should be 400, got $CODE"
merchant_api -X POST "$API/api/orders/$ORDER3_ID/accept" >/dev/null
wait_value "$API/api/orders/$ORDER3_ID" status ACCEPTED 5 || fail "order3 not accepted"
api -X POST "$API/api/orders/$ORDER3_ID/complete" >/dev/null
wait_value "$API/api/orders/$ORDER3_ID" status COMPLETED 5 || fail "order3 not completed"
pass "order $ORDER3_ID PAID -> ACCEPTED -> COMPLETED, duplicate notify ignored, accept auth ok"

echo "== 4. 已取消后支付回调自动退款 =="
ORDER4_JSON=$(api -X POST "$API/api/orders" -H "Content-Type: application/json" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}")
ORDER4_ID=$(echo "$ORDER4_JSON" | json_field id)
PAY4_JSON=$(api -X POST "$API/api/orders/$ORDER4_ID/pay")
PAY4_NO=$(echo "$PAY4_JSON" | json_field payNo)
wait_value "$API/api/orders/$ORDER4_ID" status CANCELED 30 || fail "order4 not canceled by timeout"
ORDER4_AMOUNT=$(api "$API/api/orders/$ORDER4_ID" | json_field amount)
notify_pay "$ORDER4_ID" "$PAY4_NO" "$ORDER4_AMOUNT" true
wait_value "$API/api/orders/$ORDER4_ID" status REFUNDED 10 || fail "late payment not refunded"
pass "order $ORDER4_ID late notify auto refunded"

echo "== 5. 用户取消 + 券释放 =="
COUPON2_JSON=$(issue_coupon '{"expireInSeconds":60,"discount":5}')
COUPON2_ID=$(echo "$COUPON2_JSON" | json_field id)
ORDER5_JSON=$(api -X POST "$API/api/orders" -H "Content-Type: application/json" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}],\"couponId\":$COUPON2_ID}")
ORDER5_ID=$(echo "$ORDER5_JSON" | json_field id)
api -X POST "$API/api/orders/$ORDER5_ID/cancel" >/dev/null
wait_value "$API/api/orders/$ORDER5_ID" status CANCELED 5 || fail "order5 not canceled"
wait_value "$API/api/coupons/$COUPON2_ID" status UNUSED 5 || fail "coupon2 not released"
pass "order $ORDER5_ID canceled, coupon released"

echo "== 6. 预约提醒 =="
APPT_JSON=$(api -X POST "$API/api/appointments" -H "Content-Type: application/json" \
  -d '{"shopId":1,"appointInSeconds":125}')
APPT_ID=$(echo "$APPT_JSON" | json_field id)
wait_value "$API/api/appointments/$APPT_ID" status REMINDED 30 || fail "appointment not reminded"
wait_task APPOINTMENT_REMIND "$APPT_ID" 10 || fail "reminder task"
pass "appointment $APPT_ID reminded"

echo "== 7. 券到期 =="
COUPON3_JSON=$(issue_coupon '{"expireInSeconds":10,"discount":5}')
COUPON3_ID=$(echo "$COUPON3_JSON" | json_field id)
wait_value "$API/api/coupons/$COUPON3_ID" status EXPIRED 30 || fail "coupon not expired"
wait_task COUPON_EXPIRE "$COUPON3_ID" 10 || fail "coupon expire task"
pass "coupon $COUPON3_ID expired"

echo "== 8. 商家超时退款（复用任务重试） =="
ORDER6_JSON=$(api -X POST "$API/api/orders" -H "Content-Type: application/json" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}")
ORDER6_ID=$(echo "$ORDER6_JSON" | json_field id)
PAY6_JSON=$(api -X POST "$API/api/orders/$ORDER6_ID/pay")
PAY6_NO=$(echo "$PAY6_JSON" | json_field payNo)
ORDER6_AMOUNT=$(api "$API/api/orders/$ORDER6_ID" | json_field amount)
notify_pay "$ORDER6_ID" "$PAY6_NO" "$ORDER6_AMOUNT" true
wait_value "$API/api/orders/$ORDER6_ID" status PAID 10 || fail "order6 not PAID"
# 【修改为】Tier A：退款不再是一次状态翻转；等待 accept-timeout 任务执行 mock 退款后变 REFUNDED。
wait_value "$API/api/orders/$ORDER6_ID" status REFUNDED 30 || fail "order6 not refunded by accept timeout"
wait_task MERCHANT_ACCEPT_TIMEOUT "$ORDER6_ID" 10 || fail "accept-timeout/refund task"
pass "order $ORDER6_ID refunded after merchant accept timeout"

echo "== 9. 回调金额校验 =="
ORDER7_JSON=$(api -X POST "$API/api/orders" -H "Content-Type: application/json" \
  -d "{\"shopId\":1,\"items\":[{\"productId\":$PRODUCT_ID,\"quantity\":1}]}")
ORDER7_ID=$(echo "$ORDER7_JSON" | json_field id)
PAY7_JSON=$(api -X POST "$API/api/orders/$ORDER7_ID/pay")
PAY7_NO=$(echo "$PAY7_JSON" | json_field payNo)
ORDER7_AMOUNT=$(api "$API/api/orders/$ORDER7_ID" | json_field amount)
WRONG_AMOUNT=$("$PY" -c "print(float('$ORDER7_AMOUNT')+1)")
CODE=$(curl -s -o /dev/null -w "%{http_code}" -X POST "$API/api/pay/notify" \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":$ORDER7_ID,\"payNo\":\"$PAY7_NO\",\"amount\":$WRONG_AMOUNT,\"sign\":\"$(sign "$ORDER7_ID" "$PAY7_NO" "$WRONG_AMOUNT")\",\"success\":true}")
[ "$CODE" = "400" ] || fail "wrong amount callback should be 400, got $CODE"
wait_value "$API/api/orders/$ORDER7_ID" status PAYING 5 || fail "order7 should stay PAYING after wrong amount"
pass "wrong amount callback rejected, order stays PAYING"

echo "== 10. 管理接口 =="
curl -sf "$API/api/admin/metrics" >/dev/null || fail "metrics"
curl -sf "$API/api/admin/reconcile" >/dev/null || fail "reconcile"
pass "metrics / reconcile reachable"

echo "ALL ACCEPTANCE CHECKS PASSED"
