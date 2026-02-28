set -e
echo "=== Build Simulation ==="
echo "Started: $(date)"
echo ""

echo "[1/5] Installing packages..."
apt-get update -qq > /dev/null 2>&1 && apt-get install -y -qq curl > /dev/null 2>&1
echo "      Done."

echo "[2/5] Downloading test data..."
curl -s -o /tmp/data.json https://jsonplaceholder.typicode.com/posts
wc -c < /tmp/data.json | xargs -I{} echo "      Downloaded {} bytes"

echo "[3/5] Processing data..."
cat /tmp/data.json | head -c 500
echo ""

echo "[4/5] Generating report..."
echo "      Total posts: $(cat /tmp/data.json | grep -c '"id"')"
echo "      File hash: $(sha256sum /tmp/data.json | cut -d' ' -f1)"

echo "[5/5] Cleanup..."
rm /tmp/data.json

echo ""
echo "=== Build Complete ==="
echo "Finished: $(date)"
