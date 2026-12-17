FROM eclipse-temurin:17-jdk-jammy
RUN apt-get update && apt-get install -y --no-install-recommends python3 python3-pip git ca-certificates && rm -rf /var/lib/apt/lists/*
WORKDIR /opt/check
RUN python3 -m pip install --no-cache-dir z3-solver==4.13.3.0 sympy==1.13.3
COPY scripts/bootstrap.py scripts/
RUN python3 scripts/bootstrap.py
COPY wit_check wit_check
ENV PYTHONDONTWRITEBYTECODE=1 HOME=/tmp
USER 1000:1000
ENTRYPOINT ["python3","-m","wit_check","compare","--repo","/repo","--output-dir","/out"]
