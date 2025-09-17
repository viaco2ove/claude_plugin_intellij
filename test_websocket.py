#!/usr/bin/env python3
"""
独立的WebSocket测试工具
用于测试Claude Code插件的WebSocket服务器是否可以被Claude CLI连接
"""

import websocket
import json
import time
import sys
import threading
from pathlib import Path

class WebSocketTester:
    def __init__(self, host='localhost', port=55335):
        self.host = host
        self.port = port
        self.ws = None
        self.connected = False
        self.authenticated = False
        
    def read_connection_file(self):
        """读取Claude连接文件获取认证信息"""
        claude_dir = Path.home() / ".claude" / "ide"
        if not claude_dir.exists():
            print(f"[X] Claude连接目录不存在: {claude_dir}")
            return None
            
        lock_files = list(claude_dir.glob("*.lock"))
        if not lock_files:
            print("[X] 未找到连接文件")
            return None
            
        print(f"[+] 找到 {len(lock_files)} 个连接文件:")
        for file in lock_files:
            print(f"  - {file.name}")
            
        # 尝试找到匹配端口的文件
        for file in lock_files:
            try:
                with open(file, 'r') as f:
                    config = json.load(f)
                    if config.get('port') == self.port:
                        print(f"[+] 找到匹配端口 {self.port} 的配置文件: {file.name}")
                        return config
            except Exception as e:
                print(f"[!] 读取文件 {file.name} 失败: {e}")
                
        # 如果没找到匹配的，使用最新的文件
        latest_file = max(lock_files, key=lambda f: f.stat().st_mtime)
        try:
            with open(latest_file, 'r') as f:
                config = json.load(f)
                print(f"[+] 使用最新文件 {latest_file.name}, 端口: {config.get('port')}")
                self.port = config.get('port', self.port)
                return config
        except Exception as e:
            print(f"[X] 读取最新文件失败: {e}")
            return None
    
    def on_message(self, ws, message):
        """处理接收到的消息"""
        try:
            data = json.loads(message)
            msg_type = data.get('type', 'unknown')
            print(f"[+] 收到消息: {msg_type}")
            print(f"   内容: {json.dumps(data, indent=2)}")
            
            if msg_type == 'auth_required':
                print("[*] 服务器要求认证")
                # 从连接文件获取token
                config = self.read_connection_file()
                if config and 'authToken' in config:
                    auth_msg = {
                        'type': 'auth',
                        'token': config['authToken']
                    }
                    print("[*] 发送认证token...")
                    ws.send(json.dumps(auth_msg))
                else:
                    print("[X] 无法获取认证token")
                    
            elif msg_type == 'welcome':
                print("[+] 连接成功并已认证!")
                self.authenticated = True
                
                # 发送测试消息
                test_msg = {
                    'type': 'test_message',
                    'content': '这是一条来自Python测试客户端的消息'
                }
                print("[*] 发送测试消息...")
                ws.send(json.dumps(test_msg))
                
        except json.JSONDecodeError:
            print(f"[+] 收到非JSON消息: {message}")
        except Exception as e:
            print(f"[X] 处理消息时出错: {e}")
    
    def on_error(self, ws, error):
        """处理错误"""
        print(f"[X] WebSocket错误: {error}")
    
    def on_close(self, ws, close_status_code, close_msg):
        """处理连接关闭"""
        print(f"[*] 连接已关闭. 状态码: {close_status_code}, 消息: {close_msg}")
        self.connected = False
    
    def on_open(self, ws):
        """处理连接打开"""
        print(f"[+] WebSocket连接已建立到 {self.host}:{self.port}")
        self.connected = True
        
        # 尝试直接通过头部认证
        print("[*] 连接已建立，等待服务器响应...")
    
    def test_connection(self):
        """测试WebSocket连接"""
        print(f"[*] 开始测试WebSocket连接...")
        print(f"[*] 目标: ws://{self.host}:{self.port}")
        
        # 读取连接配置
        config = self.read_connection_file()
        if not config:
            print("❌ 无法读取连接配置，使用默认设置")
            config = {}
        
        # 构建WebSocket URL
        url = f"ws://{self.host}:{self.port}"
        
        # 设置认证头
        headers = {}
        if 'authToken' in config:
            headers['Authorization'] = f"Bearer {config['authToken']}"
            headers['X-Auth-Token'] = config['authToken']
            print(f"[*] 设置认证头: Bearer {config['authToken'][:20]}...")
        
        try:
            # 创建WebSocket连接
            websocket.enableTrace(True)
            self.ws = websocket.WebSocketApp(
                url,
                header=headers,
                on_message=self.on_message,
                on_error=self.on_error,
                on_close=self.on_close,
                on_open=self.on_open
            )
            
            # 启动连接
            print("[*] 正在连接...")
            self.ws.run_forever()
            
        except KeyboardInterrupt:
            print("\n[!] 用户中断")
        except Exception as e:
            print(f"[X] 连接失败: {e}")
    
    def test_port_availability(self):
        """测试端口是否可用"""
        import socket
        print(f"[*] 测试端口 {self.port} 是否可连接...")
        
        try:
            with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
                s.settimeout(3)
                result = s.connect_ex((self.host, self.port))
                if result == 0:
                    print(f"[+] 端口 {self.port} 可以连接")
                    return True
                else:
                    print(f"[X] 端口 {self.port} 连接失败 (错误码: {result})")
                    return False
        except Exception as e:
            print(f"[X] 端口测试失败: {e}")
            return False

def main():
    print("=" * 60)
    print("Claude Code WebSocket 测试工具")
    print("=" * 60)
    
    # 解析命令行参数
    port = 55335
    if len(sys.argv) > 1:
        try:
            port = int(sys.argv[1])
        except ValueError:
            print(f"[X] 无效端口号: {sys.argv[1]}")
            sys.exit(1)
    
    tester = WebSocketTester(port=port)
    
    # 1. 测试端口连接
    if not tester.test_port_availability():
        print("\n[!] 建议:")
        print("1. 确保IntelliJ IDEA正在运行")
        print("2. 确保Claude Code插件已加载")
        print("3. 检查WebSocket服务器状态")
        sys.exit(1)
    
    print()
    
    # 2. 测试WebSocket连接
    tester.test_connection()

if __name__ == "__main__":
    main()