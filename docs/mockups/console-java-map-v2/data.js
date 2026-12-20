window.JM = {
 "project": "전환된 Java 시스템",
 "counts": {
  "programs": 12,
  "ok": 10,
  "bad": 2,
  "none": 0,
  "datasets": 25,
  "dataEdges": 40,
  "callEdges": 3
 },
 "builtAt": "2026-12-12T10:36:30.451Z",
 "programs": [
  {
   "prog": "CBACT01C",
   "name": "계좌 파일 내보내기",
   "desc": "계좌 파일을 읽어 화면에 보여 주고, 같은 내용을 세 가지 형식의 출력 파일로 씁니다.",
   "cls": "carddemo.batch.Cbact01c",
   "file": "batch/carddemo/src/carddemo/batch/Cbact01c.java",
   "node": "card",
   "group": "카드 배치",
   "status": "불일치 기록 있음",
   "runs": [
    {
     "dataset": "carddemo",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "opt-bin-low",
     "same": false,
     "at": "2026-12-06",
     "diff": {
      "file": "SYSOUT.txt",
      "record": 4,
      "cobol": "ACCT-CURR-BAL           :000000019400+",
      "java": "ACCT-CURR-BAL           :+0000000194.00",
      "same": [
       "rc.txt",
       "OUTFILE.dat",
       "ARRYFILE.dat",
       "VBRCFILE.dat"
      ]
     }
    },
    {
     "dataset": "opt-low",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [],
   "io": [
    {
     "dd": "ACCTFILE",
     "mode": "읽기"
    },
    {
     "dd": "OUTFILE",
     "mode": "쓰기"
    },
    {
     "dd": "ARRYFILE",
     "mode": "쓰기"
    },
    {
     "dd": "VBRCFILE",
     "mode": "쓰기"
    }
   ],
   "calls": [
    "날짜 형식 변환 루틴 (COBDATFT)"
   ],
   "callers": [],
   "paras": [
    {
     "para": "1000-ACCTFILE-GET-NEXT",
     "line": 165,
     "method": "p1000AcctfileGetNext"
    },
    {
     "para": "1100-DISPLAY-ACCT-RECORD",
     "line": 200,
     "method": "p1100DisplayAcctRecord"
    },
    {
     "para": "1300-POPUL-ACCT-RECORD",
     "line": 215,
     "method": "p1300PopulAcctRecord"
    },
    {
     "para": "1350-WRITE-ACCT-RECORD",
     "line": 242,
     "method": "p1350WriteAcctRecord"
    },
    {
     "para": "1400-POPUL-ARRAY-RECORD",
     "line": 253,
     "method": "p1400PopulArrayRecord"
    },
    {
     "para": "1450-WRITE-ARRY-RECORD",
     "line": 263,
     "method": "p1450WriteArryRecord"
    },
    {
     "para": "1500-POPUL-VBRC-RECORD",
     "line": 276,
     "method": "p1500PopulVbrcRecord"
    },
    {
     "para": "1550-WRITE-VB1-RECORD",
     "line": 287,
     "method": "p1550WriteVb1Record"
    },
    {
     "para": "1575-WRITE-VB2-RECORD",
     "line": 302,
     "method": "p1575WriteVb2Record"
    },
    {
     "para": "0000-ACCTFILE-OPEN",
     "line": 317,
     "method": "p0000AcctfileOpen"
    },
    {
     "para": "2000-OUTFILE-OPEN",
     "line": 334,
     "method": "p2000OutfileOpen"
    },
    {
     "para": "3000-ARRFILE-OPEN",
     "line": 352,
     "method": "p3000ArrfileOpen"
    },
    {
     "para": "4000-VBRFILE-OPEN",
     "line": 370,
     "method": "p4000VbrfileOpen"
    },
    {
     "para": "9000-ACCTFILE-CLOSE",
     "line": 388,
     "method": "p9000AcctfileClose"
    },
    {
     "para": "9999-ABEND-PROGRAM",
     "line": 406,
     "method": "p9999AbendProgram"
    },
    {
     "para": "9910-DISPLAY-IO-STATUS",
     "line": 413,
     "method": "p9910DisplayIoStatus"
    }
   ]
  },
  {
   "prog": "CBACT02C",
   "name": "카드 목록 출력",
   "desc": "카드 파일을 처음부터 끝까지 읽어 한 건씩 출력합니다.",
   "cls": "carddemo.batch.Cbact02c",
   "file": "batch/carddemo/src/carddemo/batch/Cbact02c.java",
   "node": "card",
   "group": "카드 배치",
   "status": "원본 대조됨",
   "runs": [
    {
     "dataset": "carddemo",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "opt-bin-low",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [
    "carddemo"
   ],
   "io": [
    {
     "dd": "CARDFILE",
     "mode": "읽기"
    }
   ],
   "calls": [],
   "callers": [],
   "paras": [
    {
     "para": "1000-CARDFILE-GET-NEXT",
     "line": 92,
     "method": "p1000CardfileGetNext"
    },
    {
     "para": "0000-CARDFILE-OPEN",
     "line": 118,
     "method": "p0000CardfileOpen"
    },
    {
     "para": "9000-CARDFILE-CLOSE",
     "line": 136,
     "method": "p9000CardfileClose"
    },
    {
     "para": "9999-ABEND-PROGRAM",
     "line": 154,
     "method": "p9999AbendProgram"
    },
    {
     "para": "9910-DISPLAY-IO-STATUS",
     "line": 161,
     "method": "p9910DisplayIoStatus"
    }
   ]
  },
  {
   "prog": "CBACT03C",
   "name": "카드-계좌 연결 목록 출력",
   "desc": "카드와 계좌를 잇는 교차 참조 파일을 읽어 한 건씩 출력합니다.",
   "cls": "carddemo.batch.Cbact03c",
   "file": "batch/carddemo/src/carddemo/batch/Cbact03c.java",
   "node": "card",
   "group": "카드 배치",
   "status": "원본 대조됨",
   "runs": [
    {
     "dataset": "carddemo",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "edge",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "opt-bin-low",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [
    "carddemo",
    "edge"
   ],
   "io": [
    {
     "dd": "XREFFILE",
     "mode": "읽기"
    }
   ],
   "calls": [],
   "callers": [],
   "paras": [
    {
     "para": "1000-XREFFILE-GET-NEXT",
     "line": 92,
     "method": "p1000XreffileGetNext"
    },
    {
     "para": "0000-XREFFILE-OPEN",
     "line": 118,
     "method": "p0000XreffileOpen"
    },
    {
     "para": "9000-XREFFILE-CLOSE",
     "line": 136,
     "method": "p9000XreffileClose"
    },
    {
     "para": "9999-ABEND-PROGRAM",
     "line": 154,
     "method": "p9999AbendProgram"
    },
    {
     "para": "9910-DISPLAY-IO-STATUS",
     "line": 161,
     "method": "p9910DisplayIoStatus"
    }
   ]
  },
  {
   "prog": "CBACT04C",
   "name": "카드 이자 계산",
   "desc": "거래 분류별 잔액에 공시 이율을 적용해 이자를 계산하고, 계좌 잔액을 고치며 이자 거래를 씁니다.",
   "cls": "carddemo.batch.Cbact04c",
   "file": "batch/carddemo/src/carddemo/batch/Cbact04c.java",
   "node": "card",
   "group": "카드 배치",
   "status": "원본 대조됨",
   "runs": [
    {
     "dataset": "carddemo",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "edge",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "opt-bin-low",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [
    "carddemo",
    "edge"
   ],
   "io": [
    {
     "dd": "TCATBALF",
     "mode": "읽기"
    },
    {
     "dd": "XREFFILE",
     "mode": "읽기"
    },
    {
     "dd": "ACCTFILE",
     "mode": "읽고 고침"
    },
    {
     "dd": "DISCGRP",
     "mode": "읽기"
    },
    {
     "dd": "TRANSACT",
     "mode": "쓰기"
    }
   ],
   "calls": [],
   "callers": [],
   "paras": [
    {
     "para": "0000-TCATBALF-OPEN",
     "line": 234,
     "method": "p0000TcatbalfOpen"
    },
    {
     "para": "0100-XREFFILE-OPEN",
     "line": 252,
     "method": "p0100XreffileOpen"
    },
    {
     "para": "0200-DISCGRP-OPEN",
     "line": 270,
     "method": "p0200DiscgrpOpen"
    },
    {
     "para": "0300-ACCTFILE-OPEN",
     "line": 289,
     "method": "p0300AcctfileOpen"
    },
    {
     "para": "0400-TRANFILE-OPEN",
     "line": 307,
     "method": "p0400TranfileOpen"
    },
    {
     "para": "1000-TCATBALF-GET-NEXT",
     "line": 325,
     "method": "p1000TcatbalfGetNext"
    },
    {
     "para": "1050-UPDATE-ACCOUNT",
     "line": 350,
     "method": "p1050UpdateAccount"
    },
    {
     "para": "1100-GET-ACCT-DATA",
     "line": 372,
     "method": "p1100GetAcctData"
    },
    {
     "para": "1110-GET-XREF-DATA",
     "line": 393,
     "method": "p1110GetXrefData"
    },
    {
     "para": "1200-GET-INTEREST-RATE",
     "line": 415,
     "method": "p1200GetInterestRate"
    },
    {
     "para": "1200-A-GET-DEFAULT-INT-RATE",
     "line": 443,
     "method": "p1200AGetDefaultIntRate"
    },
    {
     "para": "1300-COMPUTE-INTEREST",
     "line": 462,
     "method": "p1300ComputeInterest"
    },
    {
     "para": "1300-B-WRITE-TX",
     "line": 473,
     "method": "p1300BWriteTx"
    },
    {
     "para": "1400-COMPUTE-FEES",
     "line": 518,
     "method": "p1400ComputeFees"
    },
    {
     "para": "9000-TCATBALF-CLOSE",
     "line": 522,
     "method": "p9000TcatbalfClose"
    },
    {
     "para": "9100-XREFFILE-CLOSE",
     "line": 541,
     "method": "p9100XreffileClose"
    },
    {
     "para": "9200-DISCGRP-CLOSE",
     "line": 559,
     "method": "p9200DiscgrpClose"
    },
    {
     "para": "9300-ACCTFILE-CLOSE",
     "line": 577,
     "method": "p9300AcctfileClose"
    },
    {
     "para": "9400-TRANFILE-CLOSE",
     "line": 595,
     "method": "p9400TranfileClose"
    },
    {
     "para": "Z-GET-DB2-FORMAT-TIMESTAMP",
     "line": 613,
     "method": "zGetDb2FormatTimestamp"
    },
    {
     "para": "9999-ABEND-PROGRAM",
     "line": 628,
     "method": "p9999AbendProgram"
    },
    {
     "para": "9910-DISPLAY-IO-STATUS",
     "line": 635,
     "method": "p9910DisplayIoStatus"
    }
   ]
  },
  {
   "prog": "CBCUS01C",
   "name": "고객 목록 출력",
   "desc": "고객 파일을 처음부터 끝까지 읽어 한 건씩 출력합니다.",
   "cls": "carddemo.batch.Cbcus01c",
   "file": "batch/carddemo/src/carddemo/batch/Cbcus01c.java",
   "node": "card",
   "group": "카드 배치",
   "status": "원본 대조됨",
   "runs": [
    {
     "dataset": "carddemo",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "opt-bin-low",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [
    "carddemo"
   ],
   "io": [
    {
     "dd": "CUSTFILE",
     "mode": "읽기"
    }
   ],
   "calls": [],
   "callers": [],
   "paras": [
    {
     "para": "1000-CUSTFILE-GET-NEXT",
     "line": 92,
     "method": "p1000CustfileGetNext"
    },
    {
     "para": "0000-CUSTFILE-OPEN",
     "line": 118,
     "method": "p0000CustfileOpen"
    },
    {
     "para": "9000-CUSTFILE-CLOSE",
     "line": 136,
     "method": "p9000CustfileClose"
    },
    {
     "para": "Z-ABEND-PROGRAM",
     "line": 154,
     "method": "zAbendProgram"
    },
    {
     "para": "Z-DISPLAY-IO-STATUS",
     "line": 161,
     "method": "zDisplayIoStatus"
    }
   ]
  },
  {
   "prog": "CBTRN01C",
   "name": "일일 거래 확인",
   "desc": "일일 거래마다 카드·계좌를 찾아 보고, 찾지 못한 건을 출력합니다. 거래를 반영하지는 않습니다.",
   "cls": "carddemo.batch.Cbtrn01c",
   "file": "batch/carddemo/src/carddemo/batch/Cbtrn01c.java",
   "node": "card",
   "group": "카드 배치",
   "status": "원본 대조됨",
   "runs": [
    {
     "dataset": "carddemo",
     "same": true,
     "at": "2026-12-12"
    },
    {
     "dataset": "edge",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "missing-custfile",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "opt-bin-low",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn-bytes",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn-empty",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn-one",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [
    "carddemo",
    "edge",
    "missing-custfile",
    "trn-bytes",
    "trn-empty",
    "trn-one"
   ],
   "io": [
    {
     "dd": "DALYTRAN",
     "mode": "읽기"
    },
    {
     "dd": "CUSTFILE",
     "mode": "읽기"
    },
    {
     "dd": "XREFFILE",
     "mode": "읽기"
    },
    {
     "dd": "CARDFILE",
     "mode": "읽기"
    },
    {
     "dd": "ACCTFILE",
     "mode": "읽기"
    },
    {
     "dd": "TRANFILE",
     "mode": "읽기"
    }
   ],
   "calls": [],
   "callers": [],
   "paras": [
    {
     "para": "MAIN-PARA",
     "line": 155,
     "method": "mainPara"
    },
    {
     "para": "1000-DALYTRAN-GET-NEXT",
     "line": 202,
     "method": "p1000DalytranGetNext"
    },
    {
     "para": "2000-LOOKUP-XREF",
     "line": 227,
     "method": "p2000LookupXref"
    },
    {
     "para": "3000-READ-ACCOUNT",
     "line": 241,
     "method": "p3000ReadAccount"
    },
    {
     "para": "0000-DALYTRAN-OPEN",
     "line": 252,
     "method": "p0000DalytranOpen"
    },
    {
     "para": "0100-CUSTFILE-OPEN",
     "line": 271,
     "method": "p0100CustfileOpen"
    },
    {
     "para": "0200-XREFFILE-OPEN",
     "line": 289,
     "method": "p0200XreffileOpen"
    },
    {
     "para": "0300-CARDFILE-OPEN",
     "line": 307,
     "method": "p0300CardfileOpen"
    },
    {
     "para": "0400-ACCTFILE-OPEN",
     "line": 325,
     "method": "p0400AcctfileOpen"
    },
    {
     "para": "0500-TRANFILE-OPEN",
     "line": 343,
     "method": "p0500TranfileOpen"
    },
    {
     "para": "9000-DALYTRAN-CLOSE",
     "line": 361,
     "method": "p9000DalytranClose"
    },
    {
     "para": "9100-CUSTFILE-CLOSE",
     "line": 379,
     "method": "p9100CustfileClose"
    },
    {
     "para": "9200-XREFFILE-CLOSE",
     "line": 397,
     "method": "p9200XreffileClose"
    },
    {
     "para": "9300-CARDFILE-CLOSE",
     "line": 415,
     "method": "p9300CardfileClose"
    },
    {
     "para": "9400-ACCTFILE-CLOSE",
     "line": 433,
     "method": "p9400AcctfileClose"
    },
    {
     "para": "9500-TRANFILE-CLOSE",
     "line": 451,
     "method": "p9500TranfileClose"
    },
    {
     "para": "Z-ABEND-PROGRAM",
     "line": 469,
     "method": "zAbendProgram"
    },
    {
     "para": "Z-DISPLAY-IO-STATUS",
     "line": 476,
     "method": "zDisplayIoStatus"
    }
   ]
  },
  {
   "prog": "CBTRN02C",
   "name": "일일 거래 반영",
   "desc": "일일 거래를 검사해 거래 파일에 넣고 계좌·분류별 잔액을 고칩니다. 통과 못 한 거래는 거절 파일에 씁니다.",
   "cls": "carddemo.batch.Cbtrn02c",
   "file": "batch/carddemo/src/carddemo/batch/Cbtrn02c.java",
   "node": "card",
   "group": "카드 배치",
   "status": "원본 대조됨",
   "runs": [
    {
     "dataset": "carddemo",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "edge-trn",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "opt-bin-low",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn-bytes",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn-empty",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn-one",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [],
   "io": [
    {
     "dd": "DALYTRAN",
     "mode": "읽기"
    },
    {
     "dd": "TRANFILE",
     "mode": "쓰기"
    },
    {
     "dd": "XREFFILE",
     "mode": "읽기"
    },
    {
     "dd": "DALYREJS",
     "mode": "쓰기"
    },
    {
     "dd": "ACCTFILE",
     "mode": "읽고 고침"
    },
    {
     "dd": "TCATBALF",
     "mode": "읽고 고침"
    }
   ],
   "calls": [],
   "callers": [],
   "paras": [
    {
     "para": "0000-DALYTRAN-OPEN",
     "line": 236,
     "method": "p0000DalytranOpen"
    },
    {
     "para": "0100-TRANFILE-OPEN",
     "line": 254,
     "method": "p0100TranfileOpen"
    },
    {
     "para": "0200-XREFFILE-OPEN",
     "line": 273,
     "method": "p0200XreffileOpen"
    },
    {
     "para": "0300-DALYREJS-OPEN",
     "line": 291,
     "method": "p0300DalyrejsOpen"
    },
    {
     "para": "0400-ACCTFILE-OPEN",
     "line": 309,
     "method": "p0400AcctfileOpen"
    },
    {
     "para": "0500-TCATBALF-OPEN",
     "line": 327,
     "method": "p0500TcatbalfOpen"
    },
    {
     "para": "1000-DALYTRAN-GET-NEXT",
     "line": 345,
     "method": "p1000DalytranGetNext"
    },
    {
     "para": "1500-VALIDATE-TRAN",
     "line": 370,
     "method": "p1500ValidateTran"
    },
    {
     "para": "1500-A-LOOKUP-XREF",
     "line": 380,
     "method": "p1500ALookupXref"
    },
    {
     "para": "1500-B-LOOKUP-ACCT",
     "line": 393,
     "method": "p1500BLookupAcct"
    },
    {
     "para": "2000-POST-TRANSACTION",
     "line": 424,
     "method": "p2000PostTransaction"
    },
    {
     "para": "2500-WRITE-REJECT-REC",
     "line": 446,
     "method": "p2500WriteRejectRec"
    },
    {
     "para": "2700-UPDATE-TCATBAL",
     "line": 467,
     "method": "p2700UpdateTcatbal"
    },
    {
     "para": "2700-A-CREATE-TCATBAL-REC",
     "line": 503,
     "method": "p2700ACreateTcatbalRec"
    },
    {
     "para": "2700-B-UPDATE-TCATBAL-REC",
     "line": 526,
     "method": "p2700BUpdateTcatbalRec"
    },
    {
     "para": "2800-UPDATE-ACCOUNT-REC",
     "line": 545,
     "method": "p2800UpdateAccountRec"
    },
    {
     "para": "2900-WRITE-TRANSACTION-FILE",
     "line": 562,
     "method": "p2900WriteTransactionFile"
    },
    {
     "para": "9000-DALYTRAN-CLOSE",
     "line": 582,
     "method": "p9000DalytranClose"
    },
    {
     "para": "9100-TRANFILE-CLOSE",
     "line": 600,
     "method": "p9100TranfileClose"
    },
    {
     "para": "9200-XREFFILE-CLOSE",
     "line": 619,
     "method": "p9200XreffileClose"
    },
    {
     "para": "9300-DALYREJS-CLOSE",
     "line": 637,
     "method": "p9300DalyrejsClose"
    },
    {
     "para": "9400-ACCTFILE-CLOSE",
     "line": 655,
     "method": "p9400AcctfileClose"
    },
    {
     "para": "9500-TCATBALF-CLOSE",
     "line": 674,
     "method": "p9500TcatbalfClose"
    },
    {
     "para": "Z-GET-DB2-FORMAT-TIMESTAMP",
     "line": 692,
     "method": "zGetDb2FormatTimestamp"
    },
    {
     "para": "9999-ABEND-PROGRAM",
     "line": 707,
     "method": "p9999AbendProgram"
    },
    {
     "para": "9910-DISPLAY-IO-STATUS",
     "line": 714,
     "method": "p9910DisplayIoStatus"
    }
   ]
  },
  {
   "prog": "CBTRN03C",
   "name": "거래 내역 보고서",
   "desc": "날짜 범위 안의 거래를 카드·유형·분류 이름과 함께 보고서 파일에 씁니다.",
   "cls": "carddemo.batch.Cbtrn03c",
   "file": "batch/carddemo/src/carddemo/batch/Cbtrn03c.java",
   "node": "card",
   "group": "카드 배치",
   "status": "불일치 기록 있음",
   "runs": [
    {
     "dataset": "opt-bin-low",
     "same": false,
     "at": "2026-12-06",
     "diff": {
      "file": "SYSOUT.txt",
      "record": 303,
      "cobol": "TRAN-AMT 00000076566+",
      "java": "TRAN-AMT +000000765.66",
      "same": [
       "rc.txt",
       "TRANREPT.dat"
      ]
     }
    },
    {
     "dataset": "opt-low",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn03",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn03-badcard",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn03-cut",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn03-empty",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "trn03-noparm",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [],
   "io": [
    {
     "dd": "TRANFILE",
     "mode": "읽기"
    },
    {
     "dd": "CARDXREF",
     "mode": "읽기"
    },
    {
     "dd": "TRANTYPE",
     "mode": "읽기"
    },
    {
     "dd": "TRANCATG",
     "mode": "읽기"
    },
    {
     "dd": "TRANREPT",
     "mode": "쓰기"
    },
    {
     "dd": "DATEPARM",
     "mode": "읽기"
    }
   ],
   "calls": [],
   "callers": [],
   "paras": [
    {
     "para": "0550-DATEPARM-READ",
     "line": 220,
     "method": "p0550DateparmRead"
    },
    {
     "para": "1000-TRANFILE-GET-NEXT",
     "line": 248,
     "method": "p1000TranfileGetNext"
    },
    {
     "para": "1100-WRITE-TRANSACTION-REPORT",
     "line": 274,
     "method": "p1100WriteTransactionReport"
    },
    {
     "para": "1110-WRITE-PAGE-TOTALS",
     "line": 293,
     "method": "p1110WritePageTotals"
    },
    {
     "para": "1120-WRITE-ACCOUNT-TOTALS",
     "line": 306,
     "method": "p1120WriteAccountTotals"
    },
    {
     "para": "1110-WRITE-GRAND-TOTALS",
     "line": 318,
     "method": "p1110WriteGrandTotals"
    },
    {
     "para": "1120-WRITE-HEADERS",
     "line": 324,
     "method": "p1120WriteHeaders"
    },
    {
     "para": "1111-WRITE-REPORT-REC",
     "line": 343,
     "method": "p1111WriteReportRec"
    },
    {
     "para": "1120-WRITE-DETAIL",
     "line": 361,
     "method": "p1120WriteDetail"
    },
    {
     "para": "0000-TRANFILE-OPEN",
     "line": 376,
     "method": "p0000TranfileOpen"
    },
    {
     "para": "0100-REPTFILE-OPEN",
     "line": 394,
     "method": "p0100ReptfileOpen"
    },
    {
     "para": "0200-CARDXREF-OPEN",
     "line": 412,
     "method": "p0200CardxrefOpen"
    },
    {
     "para": "0300-TRANTYPE-OPEN",
     "line": 430,
     "method": "p0300TrantypeOpen"
    },
    {
     "para": "0400-TRANCATG-OPEN",
     "line": 448,
     "method": "p0400TrancatgOpen"
    },
    {
     "para": "0500-DATEPARM-OPEN",
     "line": 466,
     "method": "p0500DateparmOpen"
    },
    {
     "para": "1500-A-LOOKUP-XREF",
     "line": 484,
     "method": "p1500ALookupXref"
    },
    {
     "para": "1500-B-LOOKUP-TRANTYPE",
     "line": 494,
     "method": "p1500BLookupTrantype"
    },
    {
     "para": "1500-C-LOOKUP-TRANCATG",
     "line": 504,
     "method": "p1500CLookupTrancatg"
    },
    {
     "para": "9000-TRANFILE-CLOSE",
     "line": 514,
     "method": "p9000TranfileClose"
    },
    {
     "para": "9100-REPTFILE-CLOSE",
     "line": 532,
     "method": "p9100ReptfileClose"
    },
    {
     "para": "9200-CARDXREF-CLOSE",
     "line": 551,
     "method": "p9200CardxrefClose"
    },
    {
     "para": "9300-TRANTYPE-CLOSE",
     "line": 569,
     "method": "p9300TrantypeClose"
    },
    {
     "para": "9400-TRANCATG-CLOSE",
     "line": 587,
     "method": "p9400TrancatgClose"
    },
    {
     "para": "9500-DATEPARM-CLOSE",
     "line": 605,
     "method": "p9500DateparmClose"
    },
    {
     "para": "9999-ABEND-PROGRAM",
     "line": 626,
     "method": "p9999AbendProgram"
    },
    {
     "para": "9910-DISPLAY-IO-STATUS",
     "line": 633,
     "method": "p9910DisplayIoStatus"
    }
   ]
  },
  {
   "prog": "CBSTM03B",
   "name": "명세서용 파일 읽기",
   "desc": "명세서 프로그램(CBSTM03A)이 부르는 파일 읽기 전담 프로그램입니다. CBSTM03A는 아직 변환되지 않아 지금은 부르는 곳이 없습니다.",
   "cls": "carddemo.batch.Cbstm03b",
   "file": "batch/carddemo/src/carddemo/batch/Cbstm03b.java",
   "node": "card",
   "group": "카드 배치",
   "status": "원본 대조됨",
   "runs": [
    {
     "dataset": "carddemo",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "opt-bin-low",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [],
   "io": [
    {
     "dd": "TRNXFILE",
     "mode": "읽기"
    },
    {
     "dd": "XREFFILE",
     "mode": "읽기"
    },
    {
     "dd": "CUSTFILE",
     "mode": "읽기"
    },
    {
     "dd": "ACCTFILE",
     "mode": "읽기"
    }
   ],
   "calls": [],
   "callers": [],
   "paras": [
    {
     "para": "0000-START",
     "line": 116,
     "method": "p0000Start"
    },
    {
     "para": "9999-GOBACK",
     "line": 130,
     "method": "p9999Goback"
    },
    {
     "para": "1000-TRNXFILE-PROC",
     "line": 133,
     "method": "p1000TrnxfileProc"
    },
    {
     "para": "1900-EXIT",
     "line": 151,
     "method": "p1900Exit"
    },
    {
     "para": "1999-EXIT",
     "line": 154,
     "method": "p1999Exit"
    },
    {
     "para": "2000-XREFFILE-PROC",
     "line": 157,
     "method": "p2000XreffileProc"
    },
    {
     "para": "2900-EXIT",
     "line": 175,
     "method": "p2900Exit"
    },
    {
     "para": "2999-EXIT",
     "line": 178,
     "method": "p2999Exit"
    },
    {
     "para": "3000-CUSTFILE-PROC",
     "line": 181,
     "method": "p3000CustfileProc"
    },
    {
     "para": "3900-EXIT",
     "line": 200,
     "method": "p3900Exit"
    },
    {
     "para": "3999-EXIT",
     "line": 203,
     "method": "p3999Exit"
    },
    {
     "para": "4000-ACCTFILE-PROC",
     "line": 206,
     "method": "p4000AcctfileProc"
    },
    {
     "para": "4900-EXIT",
     "line": 225,
     "method": "p4900Exit"
    },
    {
     "para": "4999-EXIT",
     "line": 228,
     "method": "p4999Exit"
    }
   ]
  },
  {
   "prog": "INTCALC",
   "name": "수신·여신 이자 계산",
   "desc": "계좌 원장을 읽어 반올림 방식 세 가지로 이자를 내고, 세금을 떼어 결과 파일에 씁니다.",
   "cls": "bank.batch.Intcalc",
   "file": "batch/bank/src/bank/batch/Intcalc.java",
   "node": "bank",
   "group": "이자 배치",
   "status": "원본 대조됨",
   "runs": [
    {
     "dataset": "boundary",
     "same": true,
     "at": "2026-12-12"
    },
    {
     "dataset": "empty",
     "same": true,
     "at": "2026-12-12"
    },
    {
     "dataset": "korean",
     "same": true,
     "at": "2026-12-12"
    },
    {
     "dataset": "random",
     "same": true,
     "at": "2026-12-12"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [
    "boundary",
    "empty",
    "korean",
    "random"
   ],
   "io": [
    {
     "dd": "ACCTMAST",
     "mode": "읽기"
    },
    {
     "dd": "INTRSLT",
     "mode": "쓰기"
    }
   ],
   "calls": [],
   "callers": [],
   "paras": [
    {
     "para": "0000-MAIN",
     "line": 56,
     "method": "p0000Main"
    },
    {
     "para": "1000-READ",
     "line": 74,
     "method": "p1000Read"
    },
    {
     "para": "2000-PROCESS",
     "line": 80,
     "method": "p2000Process"
    },
    {
     "para": "2100-TAX",
     "line": 140,
     "method": "p2100Tax"
    },
    {
     "para": "9000-SUMMARY",
     "line": 153,
     "method": "p9000Summary"
    }
   ]
  },
  {
   "prog": "AUTHSVC",
   "name": "인증 서비스",
   "desc": "로그인·비밀번호 변경·잠금 해제를 판단합니다. 5회 실패 잠금, 90일 만료를 지키고 모든 요청을 감사 기록에 남깁니다.",
   "cls": "signon.cobol.Authsvc",
   "file": "signon/cobol/src/signon/cobol/Authsvc.java",
   "node": "signon",
   "group": "인증",
   "status": "원본 대조됨",
   "runs": [],
   "via": "SIGNBAT",
   "viaRuns": [
    {
     "dataset": "basic",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "basic-opt",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "empty",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "lockout",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "golden": [],
   "io": [
    {
     "dd": "USRSEC",
     "mode": "읽고 고침"
    },
    {
     "dd": "AUDITLOG",
     "mode": "덧붙여 쓰기"
    }
   ],
   "calls": [],
   "callers": [
    "SIGNBAT",
    "SignOnService.java"
   ],
   "paras": [
    {
     "para": "0000-MAIN",
     "line": 87,
     "method": "p0000Main"
    },
    {
     "para": "1000-SIGNON",
     "line": 123,
     "method": "p1000Signon"
    },
    {
     "para": "1100-VERIFY-USER",
     "line": 144,
     "method": "p1100VerifyUser"
    },
    {
     "para": "1110-CHECK-CREDENTIAL",
     "line": 155,
     "method": "p1110CheckCredential"
    },
    {
     "para": "1120-RECORD-FAILURE",
     "line": 181,
     "method": "p1120RecordFailure"
    },
    {
     "para": "1200-PASSWORD-AGE",
     "line": 198,
     "method": "p1200PasswordAge"
    },
    {
     "para": "2000-CHANGE-PASSWORD",
     "line": 209,
     "method": "p2000ChangePassword"
    },
    {
     "para": "2100-CHECK-POLICY",
     "line": 231,
     "method": "p2100CheckPolicy"
    },
    {
     "para": "3000-UNLOCK",
     "line": 277,
     "method": "p3000Unlock"
    },
    {
     "para": "3100-UNLOCK-TARGET",
     "line": 291,
     "method": "p3100UnlockTarget"
    },
    {
     "para": "8000-HASH-PASSWORD",
     "line": 315,
     "method": "p8000HashPassword"
    },
    {
     "para": "8100-PASSWORD-LENGTH",
     "line": 328,
     "method": "p8100PasswordLength"
    },
    {
     "para": "8200-CHAR-INDEX",
     "line": 337,
     "method": "p8200CharIndex"
    },
    {
     "para": "9000-AUDIT",
     "line": 349,
     "method": "p9000Audit"
    }
   ]
  },
  {
   "prog": "SIGNBAT",
   "name": "인증 요청 일괄 처리",
   "desc": "요청 파일의 한 줄마다 인증 서비스를 불러 결과를 결과 파일에 쓰고, 결과 코드별 건수를 출력합니다.",
   "cls": "signon.cobol.Signbat",
   "file": "signon/cobol/src/signon/cobol/Signbat.java",
   "node": "signon",
   "group": "인증",
   "status": "원본 대조됨",
   "runs": [
    {
     "dataset": "basic",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "basic-opt",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "empty",
     "same": true,
     "at": "2026-12-06"
    },
    {
     "dataset": "lockout",
     "same": true,
     "at": "2026-12-06"
    }
   ],
   "via": "",
   "viaRuns": [],
   "golden": [],
   "io": [
    {
     "dd": "SIGNREQ",
     "mode": "읽기"
    },
    {
     "dd": "SIGNRSP",
     "mode": "쓰기"
    }
   ],
   "calls": [
    "AUTHSVC"
   ],
   "callers": [],
   "paras": [
    {
     "para": "0000-MAIN",
     "line": 71,
     "method": "p0000Main"
    },
    {
     "para": "1000-READ-REQUEST",
     "line": 96,
     "method": "p1000ReadRequest"
    },
    {
     "para": "2000-PROCESS-REQUEST",
     "line": 104,
     "method": "p2000ProcessRequest"
    }
   ]
  }
 ],
 "datasets": {
  "ACCTFILE": {
   "dd": "ACCTFILE",
   "name": "계좌 파일",
   "summary": "카드 계좌의 잔액·한도·상태 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBACT01C",
     "mode": "읽기"
    },
    {
     "prog": "CBACT04C",
     "mode": "읽고 고침"
    },
    {
     "prog": "CBTRN01C",
     "mode": "읽기"
    },
    {
     "prog": "CBTRN02C",
     "mode": "읽고 고침"
    },
    {
     "prog": "CBSTM03B",
     "mode": "읽기"
    }
   ]
  },
  "ACCTMAST": {
   "dd": "ACCTMAST",
   "name": "계좌 원장",
   "summary": "수신·여신 계좌의 잔액·이율·일수 (68바이트, COMP-3 포함).",
   "org": "순차",
   "users": [
    {
     "prog": "INTCALC",
     "mode": "읽기"
    }
   ]
  },
  "ARRYFILE": {
   "dd": "ARRYFILE",
   "name": "계좌 내보내기 (반복 항목)",
   "summary": "CBACT01C가 쓰는 계좌 출력.",
   "org": "순차",
   "users": [
    {
     "prog": "CBACT01C",
     "mode": "쓰기"
    }
   ]
  },
  "AUDITLOG": {
   "dd": "AUDITLOG",
   "name": "인증 감사 기록",
   "summary": "모든 인증 요청을 한 줄씩 덧붙여 남기는 파일.",
   "org": "순차",
   "users": [
    {
     "prog": "AUTHSVC",
     "mode": "덧붙여 쓰기"
    }
   ]
  },
  "CARDFILE": {
   "dd": "CARDFILE",
   "name": "카드 파일",
   "summary": "카드 번호·유효기간·상태 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBACT02C",
     "mode": "읽기"
    },
    {
     "prog": "CBTRN01C",
     "mode": "읽기"
    }
   ]
  },
  "CARDXREF": {
   "dd": "CARDXREF",
   "name": "카드-계좌 교차 참조 (보고서용)",
   "summary": "CBTRN03C가 다른 이름으로 여는 교차 참조 파일.",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBTRN03C",
     "mode": "읽기"
    }
   ]
  },
  "CUSTFILE": {
   "dd": "CUSTFILE",
   "name": "고객 파일",
   "summary": "고객 이름·주소·연락처 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBCUS01C",
     "mode": "읽기"
    },
    {
     "prog": "CBTRN01C",
     "mode": "읽기"
    },
    {
     "prog": "CBSTM03B",
     "mode": "읽기"
    }
   ]
  },
  "DALYREJS": {
   "dd": "DALYREJS",
   "name": "거절 거래",
   "summary": "검사를 통과하지 못한 일일 거래와 사유.",
   "org": "순차",
   "users": [
    {
     "prog": "CBTRN02C",
     "mode": "쓰기"
    }
   ]
  },
  "DALYTRAN": {
   "dd": "DALYTRAN",
   "name": "일일 거래",
   "summary": "하루 동안 들어온 카드 거래.",
   "org": "순차",
   "users": [
    {
     "prog": "CBTRN01C",
     "mode": "읽기"
    },
    {
     "prog": "CBTRN02C",
     "mode": "읽기"
    }
   ]
  },
  "DATEPARM": {
   "dd": "DATEPARM",
   "name": "보고서 날짜 범위",
   "summary": "보고서 시작·끝 날짜 한 줄.",
   "org": "순차",
   "users": [
    {
     "prog": "CBTRN03C",
     "mode": "읽기"
    }
   ]
  },
  "DISCGRP": {
   "dd": "DISCGRP",
   "name": "공시 이율 그룹",
   "summary": "계좌 그룹·거래 분류별 이율 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBACT04C",
     "mode": "읽기"
    }
   ]
  },
  "INTRSLT": {
   "dd": "INTRSLT",
   "name": "이자 계산 결과",
   "summary": "계좌별 이자·세금·새 잔액 (64바이트, COMP-3 포함).",
   "org": "순차",
   "users": [
    {
     "prog": "INTCALC",
     "mode": "쓰기"
    }
   ]
  },
  "OUTFILE": {
   "dd": "OUTFILE",
   "name": "계좌 내보내기 (고정 길이)",
   "summary": "CBACT01C가 쓰는 계좌 출력.",
   "org": "순차",
   "users": [
    {
     "prog": "CBACT01C",
     "mode": "쓰기"
    }
   ]
  },
  "SIGNREQ": {
   "dd": "SIGNREQ",
   "name": "인증 요청 파일",
   "summary": "일괄 처리할 인증 요청, 한 줄에 한 건.",
   "org": "순차",
   "users": [
    {
     "prog": "SIGNBAT",
     "mode": "읽기"
    }
   ]
  },
  "SIGNRSP": {
   "dd": "SIGNRSP",
   "name": "인증 결과 파일",
   "summary": "요청마다 결과 코드와 메시지.",
   "org": "순차",
   "users": [
    {
     "prog": "SIGNBAT",
     "mode": "쓰기"
    }
   ]
  },
  "TCATBALF": {
   "dd": "TCATBALF",
   "name": "거래 분류별 잔액",
   "summary": "계좌·거래 유형·분류마다 쌓인 잔액 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBACT04C",
     "mode": "읽기"
    },
    {
     "prog": "CBTRN02C",
     "mode": "읽고 고침"
    }
   ]
  },
  "TRANCATG": {
   "dd": "TRANCATG",
   "name": "거래 분류 이름",
   "summary": "거래 분류 코드와 이름 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBTRN03C",
     "mode": "읽기"
    }
   ]
  },
  "TRANFILE": {
   "dd": "TRANFILE",
   "name": "거래 파일",
   "summary": "반영된 카드 거래.",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBTRN01C",
     "mode": "읽기"
    },
    {
     "prog": "CBTRN02C",
     "mode": "쓰기"
    },
    {
     "prog": "CBTRN03C",
     "mode": "읽기"
    }
   ]
  },
  "TRANREPT": {
   "dd": "TRANREPT",
   "name": "거래 내역 보고서",
   "summary": "CBTRN03C가 쓰는 보고서.",
   "org": "순차",
   "users": [
    {
     "prog": "CBTRN03C",
     "mode": "쓰기"
    }
   ]
  },
  "TRANSACT": {
   "dd": "TRANSACT",
   "name": "이자 거래 출력",
   "summary": "CBACT04C가 만든 이자 거래.",
   "org": "순차",
   "users": [
    {
     "prog": "CBACT04C",
     "mode": "쓰기"
    }
   ]
  },
  "TRANTYPE": {
   "dd": "TRANTYPE",
   "name": "거래 유형 이름",
   "summary": "거래 유형 코드와 이름 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBTRN03C",
     "mode": "읽기"
    }
   ]
  },
  "TRNXFILE": {
   "dd": "TRNXFILE",
   "name": "명세서용 거래 파일",
   "summary": "카드·거래 순으로 정렬된 거래 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBSTM03B",
     "mode": "읽기"
    }
   ]
  },
  "USRSEC": {
   "dd": "USRSEC",
   "name": "사용자 보안 파일",
   "summary": "사용자 ID·솔트 해시·실패 횟수·잠금 상태 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "AUTHSVC",
     "mode": "읽고 고침"
    }
   ]
  },
  "VBRCFILE": {
   "dd": "VBRCFILE",
   "name": "계좌 내보내기 (가변 길이)",
   "summary": "CBACT01C가 쓰는 계좌 출력.",
   "org": "순차",
   "users": [
    {
     "prog": "CBACT01C",
     "mode": "쓰기"
    }
   ]
  },
  "XREFFILE": {
   "dd": "XREFFILE",
   "name": "카드-계좌 교차 참조",
   "summary": "카드 번호로 계좌와 고객을 찾는 파일 (VSAM).",
   "org": "VSAM",
   "users": [
    {
     "prog": "CBACT03C",
     "mode": "읽기"
    },
    {
     "prog": "CBACT04C",
     "mode": "읽기"
    },
    {
     "prog": "CBTRN01C",
     "mode": "읽기"
    },
    {
     "prog": "CBTRN02C",
     "mode": "읽기"
    },
    {
     "prog": "CBSTM03B",
     "mode": "읽기"
    }
   ]
  }
 }
};
