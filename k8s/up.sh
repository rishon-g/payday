#!/usr/bin/env bash
# brings up the whole payday stack in a local kind cluster
# usage: k8s/up.sh            (from the repo root)
#        SKIP_BUILD=1 k8s/up.sh  to reuse an image you already built
set -euo pipefail

cd "$(dirname "$0")/.."

CLUSTER=payday
IMAGE=${IMAGE:-payday:0.1.0}
METRICS_SERVER_VERSION=v0.7.2

# build the image unless told not to
if [[ -z "${SKIP_BUILD:-}" ]]; then
  docker build -t "$IMAGE" .
fi

# create the cluster only if it isn't there yet
if ! kind get clusters | grep -qx "$CLUSTER"; then
  kind create cluster --config k8s/kind-config.yaml
fi
kubectl config use-context "kind-$CLUSTER"

# kind can't pull local images, so push it straight into the node
kind load docker-image "$IMAGE" --name "$CLUSTER"

# metrics-server for the hpa, kind's kubelet certs are self signed so it needs --kubelet-insecure-tls
kubectl apply -f "https://github.com/kubernetes-sigs/metrics-server/releases/download/${METRICS_SERVER_VERSION}/components.yaml"
if ! kubectl -n kube-system get deploy metrics-server -o jsonpath='{.spec.template.spec.containers[0].args}' | grep -q kubelet-insecure-tls; then
  kubectl -n kube-system patch deploy metrics-server --type=json \
    -p='[{"op":"add","path":"/spec/template/spec/containers/0/args/-","value":"--kubelet-insecure-tls"}]'
fi

kubectl apply -f k8s/namespace.yaml

# use the real secret if there is one, otherwise fall back to the example values
if [[ -f k8s/secret.yaml ]]; then
  kubectl apply -f k8s/secret.yaml
else
  echo "k8s/secret.yaml not found, using secret.example.yaml (fine for local, agent will be off)"
  kubectl apply -f k8s/secret.example.yaml
fi

kubectl apply -f k8s/configmap.yaml
kubectl apply -f k8s/mysql.yaml

# waits here until mysql is ready
kubectl -n payday rollout status statefulset/mysql --timeout=300s

kubectl apply -f k8s/app.yaml
kubectl -n payday rollout status deploy/payday --timeout=300s

# seed after the app is up so flyway has already made the tables
kubectl apply -f k8s/seed-job.yaml
kubectl -n payday wait --for=condition=complete job/payday-seed --timeout=600s

kubectl -n kube-system rollout status deploy/metrics-server --timeout=180s

echo
kubectl -n payday get pods,svc,hpa
echo
echo "app is on http://localhost:30080 (try /actuator/health)"
