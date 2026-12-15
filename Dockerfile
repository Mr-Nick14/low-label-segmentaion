FROM python:3.11-slim-bookworm

RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates git libgomp1 \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt /tmp/low-label-requirements.txt
ARG PYTORCH_CHANNEL=cpu
RUN python -m pip install --no-cache-dir \
        --index-url "https://download.pytorch.org/whl/${PYTORCH_CHANNEL}" torch==2.9.1 torchvision==0.24.1 \
    && python -m pip install --no-cache-dir -r /tmp/low-label-requirements.txt jupyterlab==4.5.6 \
    && python -m pip check

WORKDIR /workspace
