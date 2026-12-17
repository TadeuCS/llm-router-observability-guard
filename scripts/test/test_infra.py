"""Testes de infraestrutura (BDD): validam docker-compose.yml, CI e manifestos.

Uso: python3 -m unittest discover -s scripts/test -p 'test_*.py'
"""
import json
import pathlib
import subprocess
import unittest

import yaml

ROOT = pathlib.Path(__file__).resolve().parents[2]


def compose_config(*profiles):
    cmd = ["docker", "compose", "-f", str(ROOT / "docker-compose.yml")]
    for p in profiles:
        cmd += ["--profile", p]
    cmd += ["config", "--format", "json"]
    env = {"PATH": "/usr/bin:/bin:/usr/local/bin", "HOME": str(pathlib.Path.home())}
    return json.loads(subprocess.run(cmd, check=True, capture_output=True, text=True, env=env).stdout)


class ComposeTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.cfg = compose_config()
        cls.svc = cls.cfg["services"]
        cls.raw = yaml.safe_load((ROOT / "docker-compose.yml").read_text())["services"]

    def labels(self, name):
        return self.svc[name].get("labels", {})

    def test_deve_definir_um_unico_router_traefik(self):
        routers = [k for n in ("app-1", "app-2") for k in self.labels(n) if k.startswith("traefik.http.routers.")]
        names = {k.split(".")[3] for k in routers}
        self.assertEqual(len(names), 1)
        self.assertEqual(len(routers), len(set(routers)), "labels de router duplicadas entre as replicas")

    def test_ambas_replicas_devem_declarar_o_mesmo_service(self):
        for n in ("app-1", "app-2"):
            self.assertEqual(self.labels(n).get("traefik.http.services.llm-router.loadbalancer.server.port"), "8080")
            self.assertEqual(self.labels(n).get("traefik.enable"), "true")

    def test_service_healthcheck_deve_ser_definido_uma_vez(self):
        keys = [k for n in ("app-1", "app-2") for k in self.labels(n) if "healthcheck" in k]
        self.assertEqual(len(keys), len(set(keys)))
        self.assertTrue(keys)

    def test_traefik_deve_habilitar_ping_para_o_healthcheck(self):
        cmd = self.svc["traefik"]["command"]
        self.assertIn("--ping=true", cmd)
        self.assertIn("--ping", " ".join(self.svc["traefik"]["healthcheck"]["test"]))

    def test_traefik_dashboard_deve_ficar_so_em_loopback(self):
        pub = [p for p in self.svc["traefik"]["ports"] if p["target"] == 8080]
        self.assertTrue(pub)
        for p in pub:
            self.assertEqual(p["host_ip"], "127.0.0.1")

    def test_docker_sock_deve_ser_somente_leitura(self):
        socks = [v for v in self.svc["traefik"]["volumes"] if "docker.sock" in v["source"]]
        self.assertTrue(all(v.get("read_only") for v in socks))

    def test_portas_de_dados_devem_ficar_em_loopback(self):
        for name in ("postgres", "redis", "localstack"):
            for p in self.svc[name]["ports"]:
                self.assertEqual(p["host_ip"], "127.0.0.1", name)

    def test_nenhuma_imagem_latest(self):
        for name, s in self.svc.items():
            if "image" in s:
                self.assertFalse(s["image"].endswith(":latest") or ":" not in s["image"], f"{name}: {s['image']}")

    def test_limites_de_memoria_definidos(self):
        expected = {"app-1": 512, "app-2": 512, "postgres": 256, "redis": 128, "localstack": 768}
        for name, mb in expected.items():
            self.assertEqual(int(self.svc[name]["mem_limit"]), mb * 1024 * 1024, name)

    def test_servicos_devem_ter_restart_policy(self):
        for name, s in self.svc.items():
            self.assertIn("restart", s, name)

    def test_dashboard_so_no_profile_ui(self):
        self.assertNotIn("dashboard", self.svc)
        self.assertIn("dashboard", compose_config("ui")["services"])

    def test_traefik_nao_depende_de_apps_para_subir(self):
        # evita deadlock: apps ficam healthy independentemente do gateway
        self.assertNotIn("app-1", self.svc["traefik"].get("depends_on", {}))

    def test_env_example_cobre_variaveis_do_compose(self):
        text = (ROOT / ".env.example").read_text()
        for var in ("POSTGRES_PORT", "REDIS_PORT", "LOCALSTACK_PORT", "HTTP_PORT", "TRAEFIK_DASHBOARD_PORT", "DASHBOARD_PORT"):
            self.assertIn(var + "=", text)


class BackendDockerfileTest(unittest.TestCase):
    def setUp(self):
        self.text = (ROOT / "backend/Dockerfile").read_text()

    def test_deve_rodar_como_usuario_nao_root(self):
        self.assertRegex(self.text, r"(?m)^USER\s+(?!root)\S+")

    def test_deve_limitar_memoria_da_jvm_por_percentual(self):
        self.assertIn("MaxRAMPercentage", self.text)

    def test_deve_ter_curl_para_o_healthcheck_do_compose(self):
        self.assertIn("curl", self.text)

    def test_nao_deve_usar_tag_flutuante(self):
        self.assertNotIn(":latest", self.text)

    def test_dockerignore_deve_excluir_target(self):
        self.assertIn("target/", (ROOT / "backend/.dockerignore").read_text())


class PipelinesTest(unittest.TestCase):
    def test_workflow_github_deve_seguir_hardening(self):
        text = (ROOT / ".github/workflows/ci-cd.yml").read_text()
        wf = yaml.safe_load(text)
        self.assertEqual(wf["permissions"], {"contents": "read"})
        self.assertIn("persist-credentials: false", text)
        for line in text.splitlines():
            if "uses:" in line:
                ref = line.split("@", 1)[1].split()[0]
                self.assertRegex(ref, r"^[0-9a-f]{40}$", line)

    def test_gitlab_ci_deve_ter_estagios_esperados(self):
        ci = yaml.safe_load((ROOT / ".gitlab-ci.yml").read_text())
        self.assertEqual(ci["stages"], ["build", "test", "sast", "package", "gitops"])

    def test_manifestos_k8s_devem_existir_com_kinds_esperados(self):
        kinds = set()
        for f in (ROOT / "deploy").rglob("*.yaml"):
            kinds |= {d["kind"] for d in yaml.safe_load_all(f.read_text()) if d}
        self.assertTrue({"Deployment", "Service", "HorizontalPodAutoscaler", "PodDisruptionBudget", "Application"} <= kinds)

    def test_deployment_sem_tag_latest_e_nao_root(self):
        dep = yaml.safe_load((ROOT / "deploy/deployment.yaml").read_text())
        c = dep["spec"]["template"]["spec"]["containers"][0]
        self.assertNotIn(":latest", c["image"])
        self.assertTrue(dep["spec"]["template"]["spec"]["securityContext"]["runAsNonRoot"])
        self.assertIn("readinessProbe", c)


if __name__ == "__main__":
    unittest.main()
