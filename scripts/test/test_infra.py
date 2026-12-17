"""Testes de infraestrutura (BDD): validam docker-compose.yml, CI e manifestos.

Uso: python3 -m unittest discover -s scripts/test -p 'test_*.py'
"""
import json
import pathlib
import re
import shutil
import subprocess
import tempfile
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

    def test_should_not_define_traefik_router_on_replicas(self):
        """Router vive no arquivo dinamico: se app-1 cair, o router nao pode sumir."""
        for n in ("app-1", "app-2"):
            routers = [k for k in self.labels(n) if k.startswith("traefik.http.routers.")]
            self.assertEqual(routers, [], f"{n} define router por label")

    def test_should_declare_identical_traefik_labels_on_both_replicas(self):
        self.assertEqual(self.labels("app-1"), self.labels("app-2"))
        for n in ("app-1", "app-2"):
            self.assertEqual(self.labels(n).get("traefik.http.services.llm-router.loadbalancer.server.port"), "8080")
            self.assertEqual(self.labels(n).get("traefik.enable"), "true")
            self.assertIn("traefik.http.services.llm-router.loadbalancer.healthcheck.path", self.labels(n))

    def test_should_enable_traefik_file_provider_with_read_only_mount(self):
        cmd = self.svc["traefik"]["command"]
        self.assertIn("--providers.file.directory=/etc/traefik/dynamic", cmd)
        self.assertIn("--providers.file.watch=true", cmd)
        mounts = [v for v in self.svc["traefik"]["volumes"] if v["target"] == "/etc/traefik/dynamic"]
        self.assertEqual(len(mounts), 1)
        self.assertTrue(mounts[0].get("read_only"))

    def test_should_route_api_and_health_to_docker_service_in_dynamic_file(self):
        dyn = yaml.safe_load((ROOT / "traefik/dynamic/routes.yml").read_text())
        routers = dyn["http"]["routers"]
        self.assertEqual(len(routers), 1)
        router = routers["llm-router"]
        self.assertEqual(router["service"], "llm-router@docker")
        self.assertEqual(router["entryPoints"], ["web"])
        self.assertIn("PathPrefix(`/api`)", router["rule"])
        self.assertIn("PathPrefix(`/actuator/health`)", router["rule"])

    def test_should_pin_network_subnet_and_traefik_ip(self):
        net = self.cfg["networks"]["llm-router-net"]
        self.assertEqual(net["ipam"]["config"][0]["subnet"], "172.28.0.0/24")
        self.assertEqual(self.svc["traefik"]["networks"]["llm-router-net"]["ipv4_address"], "172.28.0.2")

    def test_should_trust_only_traefik_ip_as_forwarded_for_proxy(self):
        for n in ("app-1", "app-2"):
            self.assertEqual(self.svc[n]["environment"]["LLM_ROUTER_TRUSTED_PROXIES"], "172.28.0.2/32")

    def test_should_run_github_actions_ruleset_in_semgrep(self):
        ci = (ROOT / ".github/workflows/ci-cd.yml").read_text()
        self.assertIn("--config p/github-actions", ci)

    def test_should_use_readiness_for_container_and_balancer_healthchecks(self):
        """Readiness nao agrega Redis (fail-open); /actuator/health derrubaria as duas replicas."""
        for n in ("app-1", "app-2"):
            test = " ".join(self.svc[n]["healthcheck"]["test"])
            self.assertIn("/actuator/health/readiness", test)
            self.assertNotRegex(test, r"/actuator/health(?!/readiness)")
            self.assertEqual(self.svc[n]["healthcheck"]["start_period"], "1m0s")
            self.assertEqual(
                self.labels(n)["traefik.http.services.llm-router.loadbalancer.healthcheck.path"],
                "/actuator/health/readiness",
            )

    def test_should_enable_traefik_ping_for_healthcheck(self):
        cmd = self.svc["traefik"]["command"]
        self.assertIn("--ping=true", cmd)
        self.assertIn("--ping", " ".join(self.svc["traefik"]["healthcheck"]["test"]))

    def test_should_keep_traefik_dashboard_on_loopback(self):
        pub = [p for p in self.svc["traefik"]["ports"] if p["target"] == 8080]
        self.assertTrue(pub)
        for p in pub:
            self.assertEqual(p["host_ip"], "127.0.0.1")

    def test_should_mount_docker_sock_read_only(self):
        socks = [v for v in self.svc["traefik"]["volumes"] if "docker.sock" in v["source"]]
        self.assertTrue(all(v.get("read_only") for v in socks))

    def test_should_keep_data_ports_on_loopback(self):
        for name in ("postgres", "redis", "localstack"):
            for p in self.svc[name]["ports"]:
                self.assertEqual(p["host_ip"], "127.0.0.1", name)

    def test_should_not_use_latest_images(self):
        for name, s in self.svc.items():
            if "image" in s:
                self.assertFalse(s["image"].endswith(":latest") or ":" not in s["image"], f"{name}: {s['image']}")

    def test_should_define_memory_limits(self):
        expected = {"app-1": 512, "app-2": 512, "postgres": 256, "redis": 128, "localstack": 768}
        for name, mb in expected.items():
            self.assertEqual(int(self.svc[name]["mem_limit"]), mb * 1024 * 1024, name)

    def test_should_set_restart_policy_on_services(self):
        for name, s in self.svc.items():
            self.assertIn("restart", s, name)

    def test_should_enable_dashboard_only_in_ui_profile(self):
        self.assertNotIn("dashboard", self.svc)
        self.assertIn("dashboard", compose_config("ui")["services"])

    def test_should_not_make_traefik_depend_on_apps(self):
        # evita deadlock: apps ficam healthy independentemente do gateway
        self.assertNotIn("app-1", self.svc["traefik"].get("depends_on", {}))

    def test_should_name_network_as_traefik_docker_provider_expects(self):
        """Compose prefixa o nome da rede com o projeto; o provider Docker do Traefik precisa do nome real."""
        cmd = next(c for c in self.svc["traefik"]["command"] if c.startswith("--providers.docker.network="))
        wanted = cmd.split("=", 1)[1]
        self.assertEqual(self.cfg["networks"]["llm-router-net"]["name"], wanted)

    def test_should_cover_compose_variables_in_env_example(self):
        text = (ROOT / ".env.example").read_text()
        for var in ("POSTGRES_PORT", "REDIS_PORT", "LOCALSTACK_PORT", "HTTP_PORT", "TRAEFIK_DASHBOARD_PORT", "DASHBOARD_PORT"):
            self.assertIn(var + "=", text)


class BackendDockerfileTest(unittest.TestCase):
    def setUp(self):
        self.text = (ROOT / "backend/Dockerfile").read_text()

    def test_should_run_as_non_root_user(self):
        self.assertRegex(self.text, r"(?m)^USER\s+(?!root)\S+")

    def test_should_limit_jvm_memory_by_percentage(self):
        self.assertIn("MaxRAMPercentage", self.text)

    def test_should_have_curl_for_compose_healthcheck(self):
        self.assertIn("curl", self.text)

    def test_should_not_use_floating_tag(self):
        self.assertNotIn(":latest", self.text)

    def test_should_healthcheck_readiness_with_start_period(self):
        hc = re.search(r"(?m)^HEALTHCHECK(.*\n.*)", self.text).group(0)
        self.assertIn("/actuator/health/readiness", hc)
        self.assertIn("--start-period=", hc)

    def test_should_exclude_target_in_dockerignore(self):
        self.assertIn("target/", (ROOT / "backend/.dockerignore").read_text())


class PipelinesTest(unittest.TestCase):
    def test_should_follow_github_workflow_hardening(self):
        wf = yaml.safe_load((ROOT / ".github/workflows/ci-cd.yml").read_text())
        self.assertEqual(wf["permissions"], {"contents": "read"})
        for job_name, job in wf["jobs"].items():
            for step in job.get("steps", []):
                if "uses" in step:
                    self.assertRegex(step["uses"].split("@", 1)[1].split()[0], r"^[0-9a-f]{40}$", job_name)
                    if step["uses"].startswith("actions/checkout"):
                        self.assertIs(step["with"]["persist-credentials"], False, job_name)

    def test_should_run_gitleaks_without_git_history_in_github_workflow(self):
        """Evita 'dubious ownership' do git em volume montado de outro dono."""
        wf = yaml.safe_load((ROOT / ".github/workflows/ci-cd.yml").read_text())
        runs = [st["run"] for j in wf["jobs"].values() for st in j.get("steps", []) if "gitleaks" in st.get("run", "")]
        self.assertTrue(runs)
        for r in runs:
            self.assertIn("--no-git", r)

    def test_should_keep_traefik_fixed_ip_outside_dynamic_ip_range(self):
        """Sem ip_range, IPs dinamicos comecam em .2 e podem colidir com o IP fixo do Traefik."""
        import ipaddress
        cfg = yaml.safe_load((ROOT / "docker-compose.yml").read_text())["networks"]["llm-router-net"]["ipam"]["config"][0]
        self.assertIn("ip_range", cfg)
        rng = ipaddress.ip_network(cfg["ip_range"])
        self.assertTrue(rng.subnet_of(ipaddress.ip_network(cfg["subnet"])))
        self.assertNotIn(ipaddress.ip_address("172.28.0.2"), rng)

    def test_should_deploy_on_unprivileged_ports_with_failure_diagnostics(self):
        """Precaucao: portas nao privilegiadas no CI, com diagnostico de rede/portas em caso de falha."""
        job = yaml.safe_load((ROOT / ".github/workflows/ci-cd.yml").read_text())["jobs"]["deploy-localstack"]
        up = next(st["run"] for st in job["steps"] if st.get("name") == "subir stack")
        smoke = next(st["run"] for st in job["steps"] if st.get("name") == "smoke")
        http = int(re.search(r"HTTP_PORT=(\d+)", up).group(1))
        dash = int(re.search(r"TRAEFIK_DASHBOARD_PORT=(\d+)", up).group(1))
        self.assertGreater(min(http, dash), 1024)
        self.assertIn(f"127.0.0.1:{http}", smoke)
        diag = "\n".join(st["run"] for st in job["steps"] if st.get("if") == "failure()")
        self.assertIn("ss -ltnp", diag)
        self.assertIn("docker network ls", diag)
        self.assertIn("docker network inspect", diag)
        self.assertNotIn("Config.Env", diag)

    def test_should_have_expected_gitlab_stages(self):
        ci = yaml.safe_load((ROOT / ".gitlab-ci.yml").read_text())
        self.assertEqual(ci["stages"], ["build", "test", "sast", "package", "gitops"])

    def test_should_have_expected_k8s_kinds(self):
        kinds = set()
        for f in (ROOT / "deploy").rglob("*.yaml"):
            kinds |= {d["kind"] for d in yaml.safe_load_all(f.read_text()) if d}
        self.assertTrue({"Deployment", "Service", "HorizontalPodAutoscaler", "PodDisruptionBudget", "Application"} <= kinds)

    def test_should_deploy_without_latest_tag_as_non_root(self):
        dep = yaml.safe_load((ROOT / "deploy/deployment.yaml").read_text())
        c = dep["spec"]["template"]["spec"]["containers"][0]
        self.assertNotIn(":latest", c["image"])
        self.assertTrue(dep["spec"]["template"]["spec"]["securityContext"]["runAsNonRoot"])
        self.assertIn("readinessProbe", c)

    def test_should_not_declare_gitlab_coverage_regex_the_build_cannot_satisfy(self):
        """O jacoco:report nao imprime total no log; regex nunca casaria. Cobertura: relatorio + Sonar."""
        ci = yaml.safe_load((ROOT / ".gitlab-ci.yml").read_text())
        self.assertNotIn("coverage", ci["test"])
        self.assertIn("backend/target/site/jacoco", ci["test"]["artifacts"]["paths"])

    def test_should_use_gitops_script_in_gitlab_job(self):
        ci = yaml.safe_load((ROOT / ".gitlab-ci.yml").read_text())
        script = "\n".join(ci["gitops"]["script"])
        self.assertIn("gitops-bump-tag.sh", script)
        self.assertNotIn("sed -i", script)

    def test_should_use_spring_probe_endpoints_with_startup_probe(self):
        dep = yaml.safe_load((ROOT / "deploy/deployment.yaml").read_text())
        c = dep["spec"]["template"]["spec"]["containers"][0]
        self.assertEqual(c["livenessProbe"]["httpGet"]["path"], "/actuator/health/liveness")
        self.assertEqual(c["readinessProbe"]["httpGet"]["path"], "/actuator/health/readiness")
        self.assertIn("startupProbe", c)

    def test_should_document_probe_requirement_in_integration_doc(self):
        text = (ROOT / "docs/INTEGRATION.md").read_text()
        self.assertIn("management.endpoint.health.probes.enabled=true", text)


class DashboardTest(unittest.TestCase):
    def test_should_repeat_security_headers_inside_assets_location(self):
        conf = (ROOT / "dashboard/nginx.conf").read_text()
        block = re.search(r"location /assets/ \{(.*?)\n  \}", conf, re.S).group(1)
        for header in ("X-Content-Type-Options", "X-Frame-Options", "Referrer-Policy"):
            self.assertIn(header, block)

    def test_should_ignore_heavy_paths_in_dashboard_dockerignore(self):
        lines = (ROOT / "dashboard/.dockerignore").read_text().split()
        for entry in ("node_modules", "dist", "coverage", ".git", "docs"):
            self.assertIn(entry, lines)

    def test_should_not_ignore_files_needed_by_tsc_in_docker_build(self):
        """`npm run build` roda tsc, que compila src e mock (o teste de contrato importa mock/app.mjs)."""
        lines = (ROOT / "dashboard/.dockerignore").read_text().split()
        for needed in ("src", "mock", "tsconfig.json", "vite.config.ts", "index.html", "package.json", "package-lock.json"):
            self.assertNotIn(needed, lines)
            self.assertNotIn(needed + "/", lines)
        self.assertRegex((ROOT / "dashboard/Dockerfile").read_text(), r"(?m)^COPY \. \.$")

    def test_should_build_dashboard_with_node_22_or_newer(self):
        """Vite 8, rolldown e vitest 5 exigem Node >= 22.12."""
        from_lines = re.findall(r"(?m)^FROM\s+(\S+)", (ROOT / "dashboard/Dockerfile").read_text())
        build_image = from_lines[0]
        match = re.match(r"node:(\d+)", build_image)
        self.assertIsNotNone(match, f"imagem de build nao e node: {build_image}")
        self.assertGreaterEqual(int(match.group(1)), 22, build_image)


class RepoHygieneTest(unittest.TestCase):
    def test_should_not_track_python_bytecode(self):
        out = subprocess.run(["git", "-C", str(ROOT), "ls-files"], check=True, capture_output=True, text=True).stdout
        self.assertEqual([f for f in out.splitlines() if "__pycache__" in f or f.endswith(".pyc")], [])

    def test_should_gitignore_python_bytecode(self):
        lines = (ROOT / ".gitignore").read_text().splitlines()
        self.assertIn("__pycache__/", lines)
        self.assertIn("*.pyc", lines)


class GitopsBumpTagTest(unittest.TestCase):
    SCRIPT = ROOT / "scripts/gitops-bump-tag.sh"
    REPO = "registry.gitlab.example/group/llm-router/backend"

    def setUp(self):
        self.tmp = pathlib.Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.manifest = self.tmp / "deployment.yaml"
        shutil.copy(ROOT / "deploy/deployment.yaml", self.manifest)

    def bump(self, tag, manifest=None):
        return subprocess.run(["bash", str(self.SCRIPT), str(manifest or self.manifest), self.REPO, tag],
                              capture_output=True, text=True)

    def test_old_sed_should_not_change_real_manifest(self):
        """RED historico: o sed do job gitops nunca casava com a linha de image."""
        sed = r"s|\(image: \).*llm-router-backend.*|\1x:abc|"
        out = subprocess.run(["sed", sed, str(self.manifest)], capture_output=True, text=True).stdout
        self.assertEqual(out, self.manifest.read_text())

    def test_should_update_only_backend_image_line(self):
        before = self.manifest.read_text().splitlines()
        r = self.bump("abc1234")
        self.assertEqual(r.returncode, 0, r.stderr)
        after = self.manifest.read_text().splitlines()
        changed = [(a, b) for a, b in zip(before, after) if a != b]
        self.assertEqual(len(before), len(after))
        self.assertEqual(len(changed), 1)
        self.assertIn(f"image: {self.REPO}:abc1234", changed[0][1])
        self.assertTrue(yaml.safe_load(self.manifest.read_text()))

    def test_should_be_idempotent_with_exit_zero_when_tag_is_same(self):
        self.assertEqual(self.bump("abc1234").returncode, 0)
        snapshot = self.manifest.read_text()
        r = self.bump("abc1234")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertEqual(self.manifest.read_text(), snapshot)

    def test_should_fail_when_pattern_does_not_match(self):
        other = self.tmp / "other.yaml"
        other.write_text("apiVersion: v1\nkind: ConfigMap\n")
        r = self.bump("abc1234", other)
        self.assertNotEqual(r.returncode, 0)
        self.assertEqual(other.read_text(), "apiVersion: v1\nkind: ConfigMap\n")

    def test_should_fail_with_missing_arguments(self):
        r = subprocess.run(["bash", str(self.SCRIPT)], capture_output=True, text=True)
        self.assertNotEqual(r.returncode, 0)


class CoverageCiTest(unittest.TestCase):
    """Jobs de lint, testes e cobertura (gate de 90%) e badges estaticos do README."""

    @classmethod
    def setUpClass(cls):
        cls.text = (ROOT / ".github/workflows/ci-cd.yml").read_text()
        cls.ci = yaml.safe_load(cls.text)

    def test_should_define_backend_and_dashboard_test_jobs_and_keep_sast(self):
        for job in ("backend", "dashboard", "infra", "sast"):
            self.assertIn(job, self.ci["jobs"])

    def test_should_pin_every_action_by_full_sha(self):
        for ref in re.findall(r"uses:\s*(\S+)", self.text):
            self.assertRegex(ref, r"@[0-9a-f]{40}$", ref)

    def test_should_use_minimal_permissions_and_no_persisted_credentials(self):
        self.assertEqual(self.ci["permissions"], {"contents": "read"})
        self.assertEqual(self.text.count("persist-credentials: false"), self.text.count("actions/checkout@"))

    def test_should_cancel_in_progress_runs(self):
        self.assertTrue(self.ci["concurrency"]["cancel-in-progress"])

    def test_should_run_lint_with_zero_warnings_and_coverage_in_dashboard_job(self):
        steps = " ".join(s.get("run", "") for s in self.ci["jobs"]["dashboard"]["steps"])
        self.assertIn("npm run lint", steps)
        self.assertIn("npm run build", steps)
        self.assertIn("--coverage", steps)
        self.assertIn("--max-warnings 0", (ROOT / "dashboard/package.json").read_text())

    def test_should_publish_step_summary_and_upload_report_for_each_test_job(self):
        for job in ("backend", "dashboard"):
            steps = self.ci["jobs"][job]["steps"]
            self.assertTrue(any("GITHUB_STEP_SUMMARY" in s.get("run", "") for s in steps), job)
            uploads = [s for s in steps if "upload-artifact" in s.get("uses", "")]
            self.assertTrue(uploads and all(s.get("if") == "always()" for s in uploads), job)

    def test_should_enforce_90_percent_in_jacoco_and_vitest(self):
        pom = (ROOT / "backend/pom.xml").read_text()
        self.assertIn("<goal>check</goal>", pom)
        self.assertEqual(pom.count("<minimum>0.90</minimum>"), 2)
        vite = (ROOT / "dashboard/vite.config.ts").read_text()
        for metric in ("lines", "statements", "functions", "branches"):
            self.assertIn(f"{metric}: 90", vite)

    def test_should_show_static_badges_matching_the_measurement(self):
        readme = (ROOT / "README.md").read_text()
        for badge in ("backend%20tests-130%20passing", "backend%20coverage-95.9%25",
                      "dashboard%20tests-72%20passing", "dashboard%20coverage-100%25"):
            self.assertIn(f"img.shields.io/badge/{badge}-brightgreen", readme)
        self.assertIn("atualizados manualmente", readme)

    def test_should_summarize_vitest_results_as_markdown_table(self):
        with tempfile.TemporaryDirectory() as tmp:
            tests, cov = pathlib.Path(tmp, "t.json"), pathlib.Path(tmp, "c.json")
            tests.write_text(json.dumps({"numTotalTests": 10, "numFailedTests": 1}))
            cov.write_text(json.dumps({"total": {"lines": {"pct": 91.5}, "statements": {"pct": 92}, "branches": {"pct": 80}}}))
            out = subprocess.run(["python3", str(ROOT / "scripts/ci/summary.py"), "--name", "x",
                                  "--vitest", str(tests), "--coverage-summary", str(cov)],
                                 check=True, capture_output=True, text=True).stdout
        self.assertIn("| x | 10 | 9 | 1 | 91.50% | 92.00% | 80.00% |", out)


if __name__ == "__main__":
    unittest.main()
